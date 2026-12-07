package com.gowthaman.steady

import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Units
import com.gowthaman.steady.logic.GateVerdict
import com.gowthaman.steady.logic.PlanState
import com.gowthaman.steady.logic.PlanStates
import com.gowthaman.steady.logic.Position
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The fold: where you are, computed from the plan and the log.
 *
 * This is where the bugs will be, so the scenarios are the awkward ones rather than the
 * happy path -- a missed week, a session cut short, a skipped slot, a repeated week, a
 * check-up that does not count. Each one is a thing that will actually happen in the next
 * nine months of training.
 */
class FoldTest {

    private val plan = Fixtures.plan()
    private var dayOffset = 0
    private val runs = ArrayList<RunEntry>()
    private val links = ArrayList<SlotLink>()
    private val tests = ArrayList<TestResult>()
    private val events = ArrayList<PlanEvent>()

    private fun state(): PlanState = PlanStates.of(plan, Log(runs, links, tests, events))

    private fun nextDate(): LocalDate = LocalDate(2027, 1, 1).plus(dayOffset++, DateTimeUnit.DAY)

    private fun run(
        phaseId: String,
        weekId: String,
        sessionId: String,
        status: LinkStatus = LinkStatus.DONE,
    ) {
        val date = nextDate()
        val runId = if (status == LinkStatus.SKIPPED) "" else "r${runs.size}"
        if (status != LinkStatus.SKIPPED) {
            runs.add(
                RunEntry(
                    id = runId,
                    date = date,
                    activity = Units.RUN,
                    durationSec = 2400,
                    distance = 5.0,
                    distUnit = Units.KM,
                    loggedAt = dayOffset.toLong(),
                )
            )
        }
        links.add(
            SlotLink(
                id = "l${links.size}",
                date = date,
                runId = runId,
                planId = plan.id,
                phaseId = phaseId,
                weekId = weekId,
                sessionId = sessionId,
                status = status,
                loggedAt = dayOffset.toLong(),
            )
        )
    }

    /** Completes every required slot of a week, optionally skipping some of them instead. */
    private fun week(phaseId: String, weekId: String, skip: Set<String> = emptySet()) {
        val phase = plan.phasesById.getValue(phaseId)
        val week = phase.week(weekId)!!
        week.required.forEach { slot ->
            run(
                phaseId,
                weekId,
                slot.session,
                if (slot.session in skip) LinkStatus.SKIPPED else LinkStatus.DONE,
            )
        }
    }

    private fun phase(phaseId: String, skip: Set<String> = emptySet()) {
        plan.phasesById.getValue(phaseId).weeks.forEach { week(phaseId, it.id, skip) }
    }

    private fun checkUp(seconds: Int, testId: String = "t5k", valid: Boolean = true) {
        tests.add(
            TestResult(
                id = "x${tests.size}",
                date = nextDate(),
                planId = plan.id,
                testId = testId,
                distanceM = plan.test(testId)!!.distanceM,
                durationSec = seconds,
                valid = valid,
                loggedAt = dayOffset.toLong(),
            )
        )
    }

    private fun decide(phaseId: String, kind: EventKind) {
        events.add(
            PlanEvent(
                id = "e${events.size}",
                date = nextDate(),
                planId = plan.id,
                phaseId = phaseId,
                kind = kind,
                loggedAt = dayOffset.toLong(),
            )
        )
    }

    // ------------------------------------------------------------------ basics

    @Test
    fun `an empty log starts at the first week of the first phase`() {
        val state = state()
        val week = (state.position as Position.InWeek).week
        assertEquals("p0w1", week.week.id)
        assertEquals(1, state.weekNumber)
        // The measuring phase is phase 0, as the plan document and the field card print it.
        assertEquals(0, state.phaseNumber)
        assertEquals(listOf("e30", "e30p4"), state.upNext.map { it.session.id })
    }

    @Test
    fun `a test week runs the easy session before the check-up`() {
        phase("p0")
        phase("p1")
        decide("p1", EventKind.ADVANCE)
        // p1w6 lists the easy run first and the check-up second, even though the check-up
        // is priority 1. Priority is the drop order; the array is the running order.
        val sixth = plan.phasesById.getValue("p1").weeks.last()
        assertEquals(listOf("e30", "t5k", "e60"), sixth.slots.map { it.session })
    }

    @Test
    fun `the numbering matches the documents`() {
        assertEquals(0, plan.displayNumber(plan.phasesById.getValue("p0")))
        assertEquals(1, plan.displayNumber(plan.phasesById.getValue("p1")))
        assertEquals(6, plan.displayNumber(plan.phasesById.getValue("p6")))
        assertEquals(6, plan.trainingPhases.size)
    }

    @Test
    fun `a week stays open until every required slot is satisfied`() {
        run("p0", "p0w1", "e30")
        val state = state()
        assertEquals("p0w1", state.currentWeek!!.week.id)
        assertEquals(listOf("e30p4"), state.upNext.map { it.session.id })
        assertFalse(state.currentWeek!!.complete)
    }

    @Test
    fun `the optional third run is never needed to finish a week`() {
        phase("p0")
        week("p1", "p1w1") // the two required slots, and not the optional easy run
        val state = state()
        assertTrue(state.phase("p1")!!.weeks.first().complete)
        assertEquals("p1w2", state.currentWeek!!.week.id)
    }

    /** Eight runs a month and twelve runs a month have to be the same plan. */
    @Test
    fun `eight runs a month and twelve runs a month reach the same week`() {
        week("p0", "p0w1"); week("p0", "p0w2")
        week("p1", "p1w1"); week("p1", "p1w2")
        val lean = state().currentWeek!!.week.id

        run("p1", "p1w1", "e25")   // the optional extra, logged this time
        run("p1", "p1w2", "e30")
        assertEquals(lean, state().currentWeek!!.week.id)
    }

    @Test
    fun `a phase with no gate advances itself`() {
        week("p0", "p0w1")
        week("p0", "p0w2")
        val state = state()
        assertTrue(
            "phase 0 measures; there is nothing to decide",
            state.position is Position.InWeek,
        )
        assertEquals("p1w1", state.currentWeek!!.week.id)
        assertEquals(1, state.phaseNumber)
    }

    @Test
    fun `an unlinked run is an extra and advances nothing`() {
        runs.add(
            RunEntry(
                id = "parkrun",
                date = nextDate(),
                activity = Units.RUN,
                durationSec = 1800,
                distance = 5.0,
                distUnit = Units.KM,
            )
        )
        val state = state()
        assertEquals(listOf("parkrun"), state.extras.map { it.id })
        assertEquals("p0w1", state.currentWeek!!.week.id)
    }

    // ------------------------------------------------------------------- gates

    @Test
    fun `a finished phase waits on a decision rather than deciding itself`() {
        phase("p0")
        phase("p1")
        checkUp(39 * 60) // 39:00, inside the 39:30 gate
        val position = state().position
        assertTrue(position is Position.AwaitingDecision)
        val verdict = (position as Position.AwaitingDecision).verdict
        assertTrue("expected a pass, got $verdict", verdict is GateVerdict.Pass)
    }

    @Test
    fun `advancing is recorded and moves to the next phase`() {
        phase("p0")
        phase("p1")
        checkUp(39 * 60)
        decide("p1", EventKind.ADVANCE)
        val state = state()
        assertEquals("p2w1", state.currentWeek!!.week.id)
        assertEquals(2, state.phaseNumber)
    }

    @Test
    fun `a miss inside the tolerance reads as a pass`() {
        phase("p0")
        phase("p1")
        checkUp(40 * 60) // 40:00 against 39:30 is 1.27% over
        val verdict = (state().position as Position.AwaitingDecision).verdict
        assertTrue("expected a tolerated pass, got $verdict", verdict is GateVerdict.PassWithinTolerance)
    }

    @Test
    fun `a real miss is a miss`() {
        phase("p0")
        phase("p1")
        checkUp(41 * 60) // 3.8% over
        val verdict = (state().position as Position.AwaitingDecision).verdict
        assertTrue(verdict is GateVerdict.Miss)
        assertEquals(3.8, (verdict as GateVerdict.Miss).byPct!!, 0.1)
    }

    @Test
    fun `extending re-queues the weeks the plan names and nothing else`() {
        phase("p0")
        phase("p1")
        checkUp(41 * 60)
        decide("p1", EventKind.EXTEND)

        val state = state()
        val progress = state.phase("p1")!!
        assertEquals("six weeks plus the three repeats", 9, progress.weeks.size)
        assertEquals(1, progress.extensionsUsed)

        val week = state.currentWeek!!
        assertEquals("p1w4", week.week.id)
        assertEquals(2, week.occurrence.pass)
        assertEquals(7, week.occurrence.number)
        assertEquals(listOf("p1w4", "p1w5", "p1w6"), progress.weeks.drop(6).map { it.week.id })
    }

    @Test
    fun `a repeated week takes the runs logged after the first time round`() {
        phase("p0")
        phase("p1")
        checkUp(41 * 60)
        decide("p1", EventKind.EXTEND)
        week("p1", "p1w4") // the second time around

        val progress = state().phase("p1")!!
        val first = progress.weeks[3]
        val second = progress.weeks[6]
        assertEquals("p1w4", first.week.id)
        assertEquals("p1w4", second.week.id)
        assertTrue("the first pass keeps its own runs", first.complete)
        assertTrue("the repeat picks up the new ones", second.complete)
        assertEquals("p1w5", state().currentWeek!!.week.id)
    }

    /**
     * The early-pass rule: a test passed on too few runs means you tested fresh.
     *
     * Skipped slots complete a week and are not runs, which is what makes this reachable --
     * six weeks of skipping two sessions is a phase with eight runs in it.
     */
    @Test
    fun `a gate is not decidable until the phase has had the volume`() {
        phase("p0")
        phase("p1", skip = setOf("e30p6", "e35p6", "e35p8"))
        checkUp(38 * 60) // comfortably inside the gate
        val position = state().position
        val verdict = (position as Position.AwaitingDecision).verdict
        assertTrue("expected not-ready, got $verdict", verdict is GateVerdict.NotReady)
        assertTrue(
            (verdict as GateVerdict.NotReady).missing.any { it.contains("more runs") },
        )
        assertEquals(8, state().phase("p1")!!.runs)
    }

    /**
     * Cut short counts as a run and as progress through the week, and not as a capability.
     *
     * That distinction is the entire reason the status column exists: 18 minutes at Steady
     * is a good session and is not the thing phase 2's gate asks for.
     */
    @Test
    fun `a session cut short advances the week but fails the capability criterion`() {
        phase("p0")
        plan.phasesById.getValue("p1").weeks.forEach { w ->
            w.required.forEach { slot ->
                run(
                    "p1",
                    w.id,
                    slot.session,
                    if (slot.session == "l65") LinkStatus.PARTIAL else LinkStatus.DONE,
                )
            }
        }
        checkUp(38 * 60)

        val verdict = (state().position as Position.AwaitingDecision).verdict
        assertTrue("expected a miss, got $verdict", verdict is GateVerdict.Miss)
        assertTrue(
            verdict.results.any { it.detail.contains("65 minutes") && it.outcome.name == "MISSED" },
        )
    }

    @Test
    fun `an invalid check-up does not satisfy a gate`() {
        phase("p0")
        phase("p1")
        checkUp(38 * 60, valid = false)
        val verdict = (state().position as Position.AwaitingDecision).verdict
        assertTrue("expected not-ready, got $verdict", verdict is GateVerdict.NotReady)
    }

    @Test
    fun `a check-up run before the phase started does not count towards its gate`() {
        phase("p0")
        checkUp(38 * 60) // taken during phase 0, which is where the baseline comes from
        phase("p1")
        val verdict = (state().position as Position.AwaitingDecision).verdict
        assertTrue("phase 1 has no check-up of its own yet, got $verdict", verdict is GateVerdict.NotReady)
    }

    // --------------------------------------------------------------- the whole thing

    @Test
    fun `running the whole plan finishes it`() {
        val gateTimes = mapOf(
            "p1" to 39 * 60, "p2" to 36 * 60, "p3" to 33 * 60 + 30,
            "p4" to 31 * 60, "p5" to 29 * 60,
        )
        phase("p0")
        plan.phases.drop(1).forEach { p ->
            phase(p.id)
            if (p.id == "p6") {
                checkUp(58 * 60 + 30, testId = "t10k")
            } else {
                checkUp(gateTimes.getValue(p.id))
                // The benchmarks each phase gates on, comfortably inside their limits.
                when (p.id) {
                    "p3" -> checkUp(355, testId = "b1k")
                    "p4" -> checkUp(1075, testId = "b3k-goal")
                    "p5" -> checkUp(1795, testId = "b5k-goal")
                }
            }
            val verdict = (state().position as Position.AwaitingDecision).verdict
            assertTrue("${p.id}: expected a pass, got $verdict", verdict.passed)
            decide(p.id, EventKind.ADVANCE)
        }
        assertTrue(state().finished)
    }
}
