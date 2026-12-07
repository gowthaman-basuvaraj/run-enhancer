package com.gowthaman.steady

import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.Units
import com.gowthaman.steady.logic.Dashboards
import com.gowthaman.steady.logic.Demo
import com.gowthaman.steady.logic.PlanStates
import com.gowthaman.steady.logic.Share
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Text somebody else reads.
 *
 * Which makes the tone part of the contract: no adjectives, nothing embellished, and nothing
 * advertising this app. Somebody sharing a run is telling a friend what they did.
 */
class ShareTest {

    private val plan = Fixtures.plan()
    private val day = LocalDate(2027, 3, 14)

    private val run = RunEntry(
        id = "r1",
        date = day,
        activity = Units.RUN,
        durationSec = 4209,
        distance = 11.42,
        distUnit = Units.KM,
    )

    private val link = SlotLink(
        id = "l1",
        date = day,
        runId = run.id,
        planId = plan.id,
        phaseId = "p2",
        weekId = "p2w3",
        sessionId = "l80",
        status = LinkStatus.DONE,
        felt = 3,
    )

    @Test
    fun `an activity says what it was, what it came to, and where it sat`() {
        val text = Share.activity(plan, run, link)
        assertTrue(text, text.startsWith("Long easy run, 80 minutes"))
        assertTrue(text, text.contains("14 Mar 2027"))
        assertTrue(text, text.contains("11.42 km in 1:10:09"))
        assertTrue(text, text.contains("6:08/km"))
        assertTrue(text, text.contains("Felt 3 out of 5."))
        assertTrue(text, text.contains("Phase 2 of 6 - Learn what Steady feels like, week 3"))
    }

    /** The week as the plan numbers it, not as the queue does after an extension. */
    @Test
    fun `a repeated week is not shared as week nine of six`() {
        val text = Share.activity(plan, run, link)
        assertTrue(text, text.contains("week 3"))
        assertTrue(text, !text.contains("week 9"))
    }

    @Test
    fun `a session cut short says so`() {
        val text = Share.activity(plan, run, link.copy(status = LinkStatus.PARTIAL))
        assertTrue(text, text.contains("(cut short)"))
    }

    @Test
    fun `an unattached run keeps its own note and claims no plan`() {
        val text = Share.activity(plan, run.copy(notes = "parkrun with Anu"), null)
        assertEquals("parkrun with Anu", text.lines().first())
        assertTrue(text, !text.contains("Phase"))
        assertTrue(text, !text.contains(plan.goal.statement))
        assertEquals("two lines and no more", 2, text.lines().size)
    }

    @Test
    fun `a run with nothing said about it is just a run`() {
        assertEquals("Run", Share.activity(null, run, null).lines().first())
    }

    @Test
    fun `progress carries the shape, the check-ups and the easy pace`() {
        val history = Demo.history(plan, LocalDate(2026, 6, 1), weeks = 24, seed = 3)
        val state = PlanStates.of(plan, history.log)
        val board = Dashboards.of(plan, history.log, state, LocalDate(2026, 11, 20))
        val text = Share.progress(board)

        assertTrue(text, text.startsWith(plan.name))
        assertTrue(text, text.contains(plan.goal.statement))
        assertTrue(text, text.contains("weeks"))
        assertTrue(text, text.contains("5 km check-up"))
        assertTrue(text, text.contains("faster"))
        assertTrue(text, text.contains("at the same effort"))
    }

    /**
     * Nothing in a shared message advertises the app that produced it.
     *
     * No name, no link, no footer. The day one appears, somebody's message to a friend has
     * quietly become a referral.
     */
    @Test
    fun `nothing shared mentions the app or carries a link`() {
        val history = Demo.history(plan, LocalDate(2026, 6, 1), weeks = 20, seed = 2)
        val board = Dashboards.of(plan, history.log, upTo = LocalDate(2026, 10, 20))
        val texts = listOf(Share.progress(board), Share.activity(plan, run, link))

        texts.forEach { text ->
            val lower = text.lowercase()
            listOf("http", "play.google", "download", "get the app", "sent from", "shared via")
                .forEach {
                    assertTrue("shared text contains '$it':\n$text", !lower.contains(it))
                }
            // The app name cannot simply be banned: "Steady" is also an effort and a phase
            // name, which is what naming an app after its own vocabulary costs. What is
            // banned is a signature -- a last line that is the name and nothing else.
            val last = text.lines().last().trim().trimStart('-', ' ').lowercase()
            assertTrue("shared text ends with a signature: '$last'", last != "steady")
        }
    }

    @Test
    fun `nothing shared counts the days or grades the effort`() {
        val history = Demo.history(plan, LocalDate(2026, 6, 1), weeks = 20, seed = 5)
        val board = Dashboards.of(plan, history.log, upTo = LocalDate(2026, 10, 20))
        val text = Share.progress(board).lowercase()
        listOf("behind", "streak", "well done", "great", "amazing", "crushed", "smashed").forEach {
            assertTrue("shared text contains '$it'", !text.contains(it))
        }
    }

    @Test
    fun `an empty log still produces something readable`() {
        val board = Dashboards.of(plan, Log(), upTo = day)
        val text = Share.progress(board)
        assertTrue(text, text.startsWith(plan.name))
        assertTrue("no check-up section when there are none", !text.contains("faster"))
    }
}
