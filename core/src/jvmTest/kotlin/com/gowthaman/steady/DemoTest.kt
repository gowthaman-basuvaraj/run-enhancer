package com.gowthaman.steady

import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanFile
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.logic.Dashboards
import com.gowthaman.steady.logic.Demo
import com.gowthaman.steady.logic.PlanStates
import com.gowthaman.steady.logic.Position
import java.io.File
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Every published plan can actually be completed.
 *
 * The simulation drives the real engine day by day -- fold, ask what is next, log it, decide
 * at the gate -- so a plan whose gates cannot be met runs out of weeks here instead of
 * running out of them six months into somebody's training. That makes this the strongest
 * test in the project: it exercises the week queue, the extensions, the capability gates and
 * the pace card in the order a person would meet them.
 */
class DemoTest {

    private val start = LocalDate(2026, 1, 5)

    private fun plans(): List<Plan> {
        val dir = File(Fixtures.repoFile(Fixtures.PLAN_PATH).parent)
        return dir.listFiles { f -> PlanFile.isPlanDocument(f.name) }!!
            .sortedBy { it.name }
            .map { file ->
                when (val parsed = PlanJson.parse(file.readText())) {
                    is Parsed.Ok -> parsed.value
                    is Parsed.Failed ->
                        throw AssertionError("${file.name}: " + parsed.problems.joinToString("; "))
                }
            }
    }

    @Test
    fun `every published plan is completable at every effort level`() {
        plans().forEach { plan ->
            Demo.Effort.entries.forEach { effort ->
                val result = Demo.history(plan, start, weeks = 80, effort = effort, seed = 3)
                assertEquals(
                    "${plan.id} at ${effort.label} did not finish: ${result.stoppedEarly}",
                    null,
                    result.stoppedEarly,
                )
                val state = PlanStates.of(plan, result.log)
                assertTrue(
                    "${plan.id} at ${effort.label} stopped at ${state.position}",
                    state.position is Position.Finished,
                )
            }
        }
    }

    @Test
    fun `a patchy runner takes longer than a strong one`() {
        val plan = Fixtures.plan()
        val strong = Demo.history(plan, start, 80, Demo.Effort.STRONG, seed = 3)
        val patchy = Demo.history(plan, start, 80, Demo.Effort.PATCHY, seed = 3)
        assertTrue(
            "patchy ${patchy.days} should take longer than strong ${strong.days}",
            patchy.days > strong.days,
        )
        // Because it extends phases rather than because it dawdles.
        val patchyState = PlanStates.of(plan, patchy.log)
        assertTrue(patchyState.phases.sumOf { it.extensionsUsed } > 0)
    }

    @Test
    fun `the same seed produces the same history twice`() {
        val plan = Fixtures.plan()
        val a = Demo.history(plan, start, 30, Demo.Effort.GOOD, seed = 11)
        val b = Demo.history(plan, start, 30, Demo.Effort.GOOD, seed = 11)
        assertEquals(a.log.runs.map { it.id }, b.log.runs.map { it.id })
        assertEquals(a.log.tests.map { it.durationSec }, b.log.tests.map { it.durationSec })
    }

    @Test
    fun `the optional third run is sometimes taken`() {
        // A week is complete the moment its required slots are, so an optional slot has to
        // be picked before the last required one or it can never be reached at all.
        val plan = Fixtures.plan()
        val result = Demo.history(plan, start, 40, Demo.Effort.STRONG, seed = 5)
        val state = PlanStates.of(plan, result.log)
        val optionalDone = state.phases
            .flatMap { it.weeks }
            .flatMap { it.slots }
            .count { it.slot.optional && it.link?.status == LinkStatus.DONE }
        assertTrue("a strong runner should do some optional runs, got $optionalDone", optionalDone > 5)
    }

    @Test
    fun `an invented history produces a dashboard with a trend in it`() {
        val plan = Fixtures.plan()
        val result = Demo.history(plan, start, 30, Demo.Effort.GOOD, seed = 2)
        val board = Dashboards.of(plan, result.log, upTo = LocalDate(2026, 8, 1))

        assertTrue(board.progress.weeksDone > 0)
        assertTrue(board.anchorHistory.size >= 3)
        assertNotNull("three check-ups is enough for a line", board.projection)
        assertTrue(
            "the invented runner should be getting faster",
            board.projection!!.secPerKmPerMonth > 0,
        )
    }

    @Test
    fun `history can be slid so it ends today`() {
        val plan = Fixtures.plan()
        val generated = Demo.history(plan, start, 20, Demo.Effort.GOOD, seed = 4)
        val end = LocalDate(2027, 6, 10)
        val moved = with(Demo) { generated.endingOn(end) }

        assertEquals(end, moved.log.runs.maxOf { it.date })
        assertEquals(
            "sliding must not reorder anything",
            generated.log.runs.map { it.id },
            moved.log.runs.map { it.id },
        )
    }
}
