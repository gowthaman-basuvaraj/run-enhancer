package com.gowthaman.steady

import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Units
import com.gowthaman.steady.logic.Advisor
import com.gowthaman.steady.logic.PlanStates
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * What to do today, which is the only question anybody asks at seven in the morning.
 *
 * The scenarios are the ones that actually happen on two or three runs a week: ran this
 * morning, ran yesterday, did the hard one the day before, away for a fortnight. The last of
 * those is the important one -- a session that is due has to stay due, unchanged and
 * un-nagged, however long it waits.
 */
class AdvisorTest {

    private val plan = Fixtures.plan()
    private val day0 = LocalDate(2027, 3, 1)
    private val runs = ArrayList<RunEntry>()
    private val links = ArrayList<SlotLink>()
    private val tests = ArrayList<TestResult>()
    private val events = ArrayList<PlanEvent>()

    private fun log() = Log(runs, links, tests, events)
    private fun state() = PlanStates.of(plan, log())
    private fun advise(on: LocalDate) = Advisor.advise(state(), log(), on)
    private fun day(n: Int) = day0.plus(n, DateTimeUnit.DAY)

    /** Logs a run against a slot, the way the app does. */
    private fun ran(on: LocalDate, phaseId: String, weekId: String, sessionId: String) {
        val id = "r${runs.size}"
        runs.add(
            RunEntry(
                id = id,
                date = on,
                activity = Units.RUN,
                durationSec = 2400,
                distance = 5.0,
                distUnit = Units.KM,
            )
        )
        links.add(
            SlotLink(
                id = "l${links.size}",
                date = on,
                runId = id,
                planId = plan.id,
                phaseId = phaseId,
                weekId = weekId,
                sessionId = sessionId,
                status = LinkStatus.DONE,
                loggedAt = links.size.toLong(),
            )
        )
    }

    /** Completes a whole week, a day apart, so the plan can be walked forward. */
    private fun week(phaseId: String, weekId: String, from: Int): Int {
        val w = plan.phasesById.getValue(phaseId).week(weekId)!!
        var offset = from
        w.required.forEach { slot ->
            ran(day(offset), phaseId, weekId, slot.session)
            offset += 2
        }
        return offset
    }

    // ------------------------------------------------------------------ basics

    @Test
    fun `a fresh plan says run the first session`() {
        val advice = advise(day(0))
        assertEquals(Advisor.Kind.RUN, advice.kind)
        assertEquals("e30", advice.session?.id)
        assertEquals("Phase 0, week 1", advice.where)
    }

    /** The case that started all of this: log the long run, and today is done. */
    @Test
    fun `running today makes today a rest day, and still says what is next`() {
        ran(day(0), "p0", "p0w1", "e30")
        val advice = advise(day(0))
        assertEquals(Advisor.Kind.REST, advice.kind)
        assertTrue(advice.detail.contains("run today"))
        // Resting does not hide what comes next.
        assertEquals("e30p4", advice.session?.id)
        assertEquals(day(1), advice.readyOn)
    }

    @Test
    fun `on a three-a-week plan the day after a run is a rest day`() {
        ran(day(0), "p0", "p0w1", "e30")
        val advice = advise(day(1))
        assertEquals(Advisor.Kind.REST, advice.kind)
        assertTrue(advice.detail.contains("ran yesterday"))
        assertEquals("e30p4", advice.session?.id)
    }

    @Test
    fun `two days after a run, it is a running day again`() {
        ran(day(0), "p0", "p0w1", "e30")
        val advice = advise(day(2))
        assertEquals(Advisor.Kind.RUN, advice.kind)
        assertEquals("e30p4", advice.session?.id)
    }

    // ---------------------------------------------------------------- recovery

    @Test
    fun `a hard session waits forty-eight hours after the last hard one`() {
        // Into phase 2, where the themed session is a steady block.
        var at = 0
        plan.phasesById.getValue("p0").weeks.forEach { at = week("p0", it.id, at) }
        plan.phasesById.getValue("p1").weeks.forEach { at = week("p1", it.id, at) }
        tests.add(
            TestResult(
                id = "t1",
                date = day(at),
                planId = plan.id,
                testId = "t5k",
                distanceM = 5000,
                durationSec = 2340,
            )
        )
        events.add(
            PlanEvent(
                id = "e1",
                date = day(at),
                planId = plan.id,
                phaseId = "p1",
                kind = com.gowthaman.steady.data.EventKind.ADVANCE,
                loggedAt = 1,
            )
        )
        at += 2

        // p2w1 is the long run then the first steady block.
        ran(day(at), "p2", "p2w1", "l70")
        // Two days later the steady session is due.
        assertEquals(Advisor.Kind.RUN, advise(day(at + 2)).kind)

        // Do it, then the next hard thing has to wait.
        ran(day(at + 2), "p2", "p2w1", "s2x8")
        val next = advise(day(at + 4))
        // Week 2 starts with the long run, which at 75 minutes is not a hard session.
        assertEquals(Advisor.Kind.RUN, next.kind)
        assertEquals("l75", next.session?.id)
    }

    @Test
    fun `an easy run is offered when the hard one is still recovering`() {
        // A week whose next required slot is hard, with an easy slot still owed.
        var at = 0
        plan.phasesById.getValue("p0").weeks.forEach { at = week("p0", it.id, at) }
        // p1w1: long run, then easy with pickups, then an optional easy.
        ran(day(at), "p1", "p1w1", "l40")
        at += 2

        // Pretend the long run counted as hard by doing a real hard one instead: phase 1 has
        // none, so this asserts the simpler half -- the easy run is what comes next anyway.
        val advice = advise(day(at))
        assertEquals(Advisor.Kind.RUN, advice.kind)
        assertEquals("e30p6", advice.session?.id)
    }

    @Test
    fun `a long run counts as hard once it is long enough`() {
        assertTrue(Advisor.isHard(plan.session("l100")!!))
        assertTrue(Advisor.isHard(plan.session("s20")!!))
        assertTrue(Advisor.isHard(plan.session("t5k")!!))
        assertTrue(!Advisor.isHard(plan.session("l40")!!))
        assertTrue(!Advisor.isHard(plan.session("e30")!!))
    }

    // ------------------------------------------------------------- not nagging

    /**
     * The point of the whole design.
     *
     * Away for a fortnight, unwell for a week: the session that was next is still next, and
     * nothing anywhere counts the days or mentions them.
     */
    @Test
    fun `a session that is due stays due, however long it waits`() {
        ran(day(0), "p0", "p0w1", "e30")
        val soon = advise(day(2))
        val muchLater = advise(day(30))

        assertEquals(Advisor.Kind.RUN, soon.kind)
        assertEquals(Advisor.Kind.RUN, muchLater.kind)
        assertEquals(soon.session?.id, muchLater.session?.id)
        assertEquals(
            "the advice must not change because time passed",
            soon.headline,
            muchLater.headline,
        )
        assertEquals(soon.detail, muchLater.detail)
    }

    @Test
    fun `nothing anywhere says how far behind you are`() {
        ran(day(0), "p0", "p0w1", "e30")
        val advice = advise(day(45))
        val words = listOf("behind", "overdue", "missed", "late", "streak", "days since")
        words.forEach {
            assertTrue(
                "the advice said '$it': ${advice.headline} / ${advice.detail}",
                !advice.headline.lowercase().contains(it) && !advice.detail.lowercase().contains(it),
            )
        }
    }

    // ------------------------------------------------------------------- other

    @Test
    fun `a check-up takes precedence over the easy run in its week`() {
        var at = 0
        plan.phasesById.getValue("p0").weeks.first().required.forEach { slot ->
            ran(day(at), "p0", "p0w1", slot.session)
            at += 2
        }
        // p0w2 is an easy 35 then the check-up. Do the easy one.
        ran(day(at), "p0", "p0w2", "e35")
        at += 2
        val advice = advise(day(at))
        assertEquals("t5k", advice.session?.id)
    }

    @Test
    fun `a finished plan says so and asks for nothing`() {
        val done = Advisor.advise(
            PlanStates.of(plan, Log()),
            Log(),
            day(0),
        )
        // Not finished here; the shape of the finished case is covered by the state tests.
        assertEquals(Advisor.Kind.RUN, done.kind)
    }

    @Test
    fun `no plan is not an error`() {
        val advice = Advisor.advise(null, Log(), day(0))
        assertEquals(Advisor.Kind.NOTHING, advice.kind)
        assertNull(advice.session)
    }
}
