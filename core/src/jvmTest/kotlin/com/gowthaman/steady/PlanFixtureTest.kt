package com.gowthaman.steady

import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.TestCriterion
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.data.WeekKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The published plan reads cleanly, and still says what the documents say it says.
 *
 * This is the guard against the four-document drift described in CLAUDE.md: the schema, the
 * plan file, the prose plan and the field card all carry the same gate times, and only a
 * test keeps them carrying the same ones.
 */
class PlanFixtureTest {

    @Test
    fun `the published plan parses with no problems and no warnings`() {
        when (val parsed = PlanJson.parse(Fixtures.planText())) {
            is Parsed.Failed ->
                throw AssertionError("problems:\n  " + parsed.problems.joinToString("\n  "))
            is Parsed.Ok ->
                assertEquals(
                    "warnings: " + parsed.warnings.joinToString("; "),
                    emptyList<String>(),
                    parsed.warnings,
                )
        }
    }

    @Test
    fun `the plan is the size the documents claim`() {
        val plan = Fixtures.plan()
        assertEquals(7, plan.phases.size)
        assertEquals(38, plan.phases.sumOf { it.weeks.size })
        assertEquals(48, plan.sessions.size)
        assertEquals(5, plan.tests.size)
    }

    @Test
    fun `the goal is a sub-60 ten kilometres`() {
        val goal = Fixtures.plan().goal
        assertEquals(10_000, goal.distanceM)
        assertEquals(360, goal.paceSecPerKm)
        assertEquals(3600, goal.target)
    }

    /**
     * The gate times from docs/plan-sub6-10k.md, in order.
     *
     * Change a number in the plan and this fails; change it in the prose and nothing fails,
     * which is why the prose is the thing that gets edited second.
     */
    @Test
    fun `the gate times match the plan document`() {
        val plan = Fixtures.plan()
        val expected = mapOf(
            "p1" to 2370, // 39:30
            "p2" to 2190, // 36:30
            "p3" to 2040, // 34:00
            "p4" to 1890, // 31:30
            "p5" to 1770, // 29:30
            "p6" to 3599, // 10K under 60:00
        )
        expected.forEach { (phaseId, maxSec) ->
            val phase = plan.phasesById.getValue(phaseId)
            val times = phase.gate!!.criteria.filterIsInstance<TestCriterion>()
            assertEquals("$phaseId has no time criterion", true, times.isNotEmpty())
            assertEquals("$phaseId gate time", maxSec, times.first().maxSec)
        }
    }

    @Test
    fun `phase zero measures and does not test`() {
        val p0 = Fixtures.plan().phasesById.getValue("p0")
        assertEquals(Theme.MEASURE, p0.theme)
        assertEquals(null, p0.gate)
    }

    @Test
    fun `the themes climb the ladder in order`() {
        assertEquals(
            listOf(
                Theme.MEASURE,
                Theme.EASY_BASE,
                Theme.STEADY,
                Theme.SHORT_FAST,
                Theme.GOAL_PACE,
                Theme.LONG_GOAL_PACE,
                Theme.SPECIFIC,
            ),
            Fixtures.plan().phases.map { it.theme },
        )
    }

    /**
     * Every six-week phase has week 4 as a reset and ends in a test.
     *
     * The structural promise the method makes: a block cannot accidentally add distance and
     * intensity in the same week, because week 4 takes a quarter off.
     */
    @Test
    fun `every full phase resets in week four and tests at the end`() {
        Fixtures.plan().phases.filter { it.weeks.size == 6 }.forEach { phase ->
            assertEquals("${phase.id} week 4", WeekKind.RESET, phase.weeks[3].kind)
            assertTrue(
                "${phase.id} should end in a test or a taper",
                phase.weeks.last().kind == WeekKind.TEST || phase.weeks.last().kind == WeekKind.TAPER,
            )
        }
    }

    @Test
    fun `two runs a week are required and the third is optional`() {
        Fixtures.plan().phases.flatMap { it.weeks }.forEach { week ->
            assertTrue("${week.id} has no required slot", week.required.isNotEmpty())
            assertTrue("${week.id} asks for more than three runs", week.slots.size <= 3)
            assertTrue(
                "${week.id} requires more than two runs",
                week.required.size <= 2,
            )
        }
    }

    @Test
    fun `a dangling session reference is reported, not ignored`() {
        val broken = Fixtures.planText().replace("\"session\": \"l40\"", "\"session\": \"l41\"")
        val parsed = PlanJson.parse(broken)
        assertTrue(parsed is Parsed.Failed)
        val problems = (parsed as Parsed.Failed).problems
        assertTrue(
            "expected a message about l41, got: $problems",
            problems.any { it.contains("l41") },
        )
    }

    @Test
    fun `a gate on a test the phase never schedules is reported`() {
        // p2 gates on the 5 km check-up. Take the check-up out of the phase and the gate
        // becomes impossible to satisfy -- which is perfectly valid JSON, so only the
        // referential pass can see it.
        val plan = Fixtures.plan()
        val gutted = plan.copy(
            phases = plan.phases.map { phase ->
                if (phase.id != "p2") phase
                else phase.copy(
                    weeks = phase.weeks.map { week ->
                        week.copy(slots = week.slots.filterNot { it.session == "t5k" })
                    },
                )
            },
        )
        val problems = PlanJson.validate(gutted)
        assertTrue(
            "expected a message about the unreachable gate, got: $problems",
            problems.any { it.contains("t5k") && it.contains("p2") },
        )
    }

    @Test
    fun `an unknown schema version is refused rather than guessed at`() {
        val parsed = PlanJson.parse(Fixtures.planText().replace("\"schemaVersion\": 1", "\"schemaVersion\": 2"))
        assertTrue(parsed is Parsed.Failed)
        assertTrue((parsed as Parsed.Failed).problems.single().contains("schemaVersion"))
    }

    @Test
    fun `an unknown field is a warning, not a refusal`() {
        val parsed = PlanJson.parse(
            Fixtures.planText().replace("\"schemaVersion\": 1,", "\"schemaVersion\": 1,\n  \"mood\": \"brisk\",")
        )
        assertTrue("an additive field should still parse", parsed is Parsed.Ok)
        assertTrue((parsed as Parsed.Ok).warnings.any { it.contains("mood") })
    }
}
