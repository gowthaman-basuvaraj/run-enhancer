package com.gowthaman.steady

import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.TestCriterion
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.data.WeekKind
import com.gowthaman.steady.logic.Demo
import com.gowthaman.steady.logic.PlanBuilder
import com.gowthaman.steady.logic.PlanStates
import com.gowthaman.steady.logic.Position
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The plan creator may only produce plans a person could have written by hand.
 *
 * So every assertion here is one the hand-written plans also pass: it validates, its gates
 * are reachable, its reset weeks are in the right place, and the simulator can finish it.
 * The last of those is the one with teeth -- a generated plan whose gates cannot be met
 * would be worse than no creator at all, because it would look authoritative.
 */
class PlanBuilderTest {

    /** A sub-60 10K from a 42-minute 5K: the same problem the hand-written plan solves. */
    private fun seed(): Plan = PlanBuilder.newPlan(
        id = "generated-10k",
        name = "Ten kilometres under sixty",
        goalDistanceM = 10_000,
        goalPaceSecPerKm = 360,
        anchorTestSec = 2520,
        runsPerWeek = 3,
    )

    private fun full(runsPerWeek: Int = 3): Plan {
        var plan = seed()
        var anchor = 2520
        repeat(PlanBuilder.THEME_ORDER.size) { i ->
            plan = PlanBuilder.addBlock(plan, anchorTestSec = anchor, runsPerWeek = runsPerWeek)
            anchor = PlanBuilder.gateFor(anchor, i)
        }
        return plan
    }

    private fun assertValid(plan: Plan) {
        val problems = PlanJson.validate(plan)
        assertTrue("problems:\n  " + problems.joinToString("\n  "), problems.isEmpty())
    }

    @Test
    fun `a plan with only the measuring phase is already valid`() {
        assertValid(seed())
        assertEquals(1, seed().phases.size)
        assertEquals(Theme.MEASURE, seed().phases.single().theme)
    }

    @Test
    fun `a generated plan validates, round-trips, and reads back the same`() {
        val plan = full()
        assertValid(plan)

        val text = PlanJson.render(plan)
        when (val parsed = PlanJson.parse(text)) {
            is Parsed.Failed -> throw AssertionError(parsed.problems.joinToString("; "))
            is Parsed.Ok -> {
                assertEquals(plan.phases.size, parsed.value.phases.size)
                assertEquals(plan.sessions.map { it.id }, parsed.value.sessions.map { it.id })
                assertTrue(
                    "a freshly written plan should have nothing to warn about: " +
                        parsed.warnings.joinToString("; "),
                    parsed.warnings.isEmpty(),
                )
            }
        }
    }

    /**
     * The guard for a bug only the schema could see.
     *
     * Serializing with defaults on wrote `"steps": []` onto every leaf step. Kotlin read it
     * back without complaint; the published schema rejected 184 things about it.
     */
    @Test
    fun `a rendered plan carries no empty step lists and no written defaults`() {
        val text = PlanJson.render(full())
        assertTrue("a leaf step must not carry an empty step list", !text.contains("\"steps\": []"))
        assertTrue("a zero offset is the default and should not be written", !text.contains("\"paceOffsetSec\": 0"))
        assertTrue("the anchoring test still has to say so", text.contains("\"anchors\": true"))
    }

    /**
     * A written plan explains its own words; a generated one has to as well.
     *
     * Settings and `steady paces --why` render the breath test and the purpose straight out
     * of the file. A creator that leaves either blank produces a plan that is silent exactly
     * where somebody went looking for help.
     */
    @Test
    fun `a generated plan explains every effort it uses`() {
        seed().anchor.zones.forEach { zone ->
            assertTrue("${zone.key} has no breath test", !zone.breathTest.isNullOrBlank())
            assertTrue("${zone.key} does not say what it is for", !zone.purpose.isNullOrBlank())
        }
    }

    /** The ladder is the method's, and the creator may not reorder it. */
    @Test
    fun `the themes come in the order the ladder says`() {
        val plan = full()
        assertEquals(
            listOf(Theme.MEASURE) + PlanBuilder.THEME_ORDER,
            plan.phases.map { it.theme },
        )
    }

    @Test
    fun `every block resets in week four and ends with a test`() {
        val blocks = full().trainingPhases
        blocks.forEach { phase ->
            assertEquals("${phase.id} week 4", WeekKind.RESET, phase.weeks[3].kind)
        }
        blocks.dropLast(1).forEach { phase ->
            assertEquals("${phase.id} week 6", WeekKind.TEST, phase.weeks[5].kind)
        }
        // The last block ends with the thing the plan is for, not another check-up.
        val last = blocks.last()
        assertEquals(WeekKind.TAPER, last.weeks[5].kind)
        assertEquals(
            "the target run has to be scheduled, or the plan can never be finished",
            listOf("g2x1k", "target"),
            last.weeks[5].slots.map { it.session },
        )
    }

    @Test
    fun `the gates get harder and never promise more than the method allows`() {
        val plan = full()
        val anchorId = plan.anchor.testId
        // Only the check-up gates compare: the last block gates on the target run, which is
        // a different distance and so a different number entirely.
        val gates = plan.trainingPhases.mapNotNull { phase ->
            phase.gate!!.criteria.filterIsInstance<TestCriterion>()
                .firstOrNull { it.test == anchorId }?.maxSec
        }
        assertEquals("every block but the last gates on the check-up", 5, gates.size)
        gates.zipWithNext().forEach { (a, b) ->
            assertTrue("gates should tighten: $a then $b", b < a)
            val gainPct = (a - b) * 100.0 / a
            assertTrue("a block promising ${gainPct.toInt()}% is lying", gainPct <= 8.0)
        }
    }

    @Test
    fun `the long run grows by at most ten minutes and respects the goal's ceiling`() {
        val plan = full()
        val longs = plan.trainingPhases.flatMap { phase ->
            phase.weeks.take(5).map { week ->
                week.slots.first().session.drop(1).toIntOrNull() ?: 0
            }
        }
        assertTrue("a 10K plan should not go past 100 minutes", longs.max() <= 100)
        // Inside a block: build, build, build, reset, peak. The reset is the only drop.
        plan.trainingPhases.forEach { phase ->
            val inBlock = phase.weeks.take(5).map { it.slots.first().session.drop(1).toInt() }
            assertTrue("${phase.id}: $inBlock", inBlock[1] - inBlock[0] <= 10)
            assertTrue("${phase.id}: $inBlock", inBlock[2] - inBlock[1] <= 10)
            assertTrue("${phase.id} reset should drop: $inBlock", inBlock[3] < inBlock[2])
        }
    }

    /** The test with teeth: a generated plan has to be finishable. */
    @Test
    fun `a generated plan can be completed, at every effort level`() {
        val plan = full()
        Demo.Effort.entries.forEach { effort ->
            val result = Demo.history(plan, LocalDate(2026, 1, 5), weeks = 90, effort = effort, seed = 6)
            assertEquals("at ${effort.label}: ${result.stoppedEarly}", null, result.stoppedEarly)
            assertTrue(
                "at ${effort.label} it stopped at ${PlanStates.of(plan, result.log).position}",
                PlanStates.of(plan, result.log).position is Position.Finished,
            )
        }
    }

    @Test
    fun `two runs a week makes the third session optional, three makes it required`() {
        val lean = PlanBuilder.addBlock(seed(), anchorTestSec = 2520, runsPerWeek = 2)
        val full = PlanBuilder.addBlock(seed(), anchorTestSec = 2520, runsPerWeek = 3)

        assertEquals(2, lean.trainingPhases.single().weeks.first().required.size)
        assertEquals(3, full.trainingPhases.single().weeks.first().required.size)
        assertValid(lean)
        assertValid(full)
    }

    @Test
    fun `a session already in the library is reused rather than duplicated`() {
        val plan = full()
        assertEquals(
            "every session id should appear once",
            plan.sessions.map { it.id }.distinct().size,
            plan.sessions.size,
        )
    }

    @Test
    fun `a five kilometre goal keeps the long run short`() {
        var plan = PlanBuilder.newPlan(
            id = "generated-5k",
            name = "Five kilometres under thirty",
            goalDistanceM = 5_000,
            goalPaceSecPerKm = 360,
            anchorTestSec = 2100,
            runsPerWeek = 3,
        )
        repeat(4) { i ->
            plan = PlanBuilder.addBlock(plan, anchorTestSec = PlanBuilder.gateFor(2100, i), runsPerWeek = 3)
        }
        assertValid(plan)
        val longs = plan.sessions.filter { it.id.matches(Regex("l\\d+")) }
            .map { it.id.drop(1).toInt() }
        assertTrue("a 5K plan should not need 100-minute runs: ${longs.max()}", longs.max() <= 70)
    }
}
