package com.gowthaman.steady

import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.logic.PaceCards
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The table in docs/pace-card.md is the expected output.
 *
 * Not a restatement of the code's arithmetic: these rows were computed independently when
 * the document was written, and they are also printed on a page the user reads on their
 * phone. If the code and the document disagree, one of them is wrong and the build should
 * say so rather than leaving the runner to find out at 6 a.m.
 */
class PaceCardTest {

    private fun checkUp(seconds: Int, valid: Boolean = true, day: Int = 1) = TestResult(
        id = "t$seconds$day",
        date = LocalDate(2027, 1, 1).plus(day - 1, DateTimeUnit.DAY),
        planId = "sub6-10k",
        testId = "t5k",
        distanceM = 5000,
        durationSec = seconds,
        valid = valid,
    )

    /** 5K time to easy / steady / fast, straight off the published table. */
    private val table = listOf(
        Triple(43 * 60, "10:21-11:06", Triple("9:11-9:26", "8:06-8:21", "8:36")),
        Triple(42 * 60, "10:09-10:54", Triple("8:59-9:14", "7:54-8:09", "8:24")),
        Triple(39 * 60 + 30, "9:39-10:24", Triple("8:29-8:44", "7:24-7:39", "7:54")),
        Triple(36 * 60 + 30, "9:03-9:48", Triple("7:53-8:08", "6:48-7:03", "7:18")),
        Triple(34 * 60, "8:33-9:18", Triple("7:23-7:38", "6:18-6:33", "6:48")),
        Triple(31 * 60 + 30, "8:03-8:48", Triple("6:53-7:08", "5:48-6:03", "6:18")),
        Triple(30 * 60, "7:45-8:30", Triple("6:35-6:50", "5:30-5:45", "6:00")),
        Triple(29 * 60 + 30, "7:39-8:24", Triple("6:29-6:44", "5:24-5:39", "5:54")),
        Triple(28 * 60 + 45, "7:30-8:15", Triple("6:20-6:35", "5:15-5:30", "5:45")),
        Triple(28 * 60, "7:21-8:06", Triple("6:11-6:26", "5:06-5:21", "5:36")),
    )

    @Test
    fun `every row of the published pace table resolves the same way`() {
        val plan = Fixtures.plan()
        table.forEach { (seconds, easy, rest) ->
            val (steady, fast, testPace) = rest
            val card = PaceCards.of(plan, listOf(checkUp(seconds)))
            val at = "at ${formatTime(seconds)}"
            assertEquals("$at test pace", testPace, formatTime(card.testPaceSec))
            assertEquals("$at easy", easy, card.paceText("easy"))
            assertEquals("$at steady", steady, card.paceText("steady"))
            assertEquals("$at fast", fast, card.paceText("fast"))
        }
    }

    @Test
    fun `goal pace does not move when the anchor does`() {
        val plan = Fixtures.plan()
        table.forEach { (seconds, _, _) ->
            val card = PaceCards.of(plan, listOf(checkUp(seconds)))
            assertEquals("6:00", card.paceText("goal"))
        }
    }

    @Test
    fun `a step offset shifts the pace without inventing a zone`() {
        val card = PaceCards.of(Fixtures.plan(), listOf(checkUp(30 * 60)))
        assertEquals("5:55", card.paceText("goal", -5))
        assertEquals("6:15", card.paceText("goal", 15))
    }

    @Test
    fun `walking and pickups have no pace at all`() {
        val card = PaceCards.of(Fixtures.plan(), listOf(checkUp(2520)))
        assertNull(card.paceText("walk"))
        assertNull(card.paceText("pickup"))
        assertTrue(card.zone("walk")!!.untimed)
    }

    @Test
    fun `before the first check-up the card comes from the plan's own guess`() {
        val plan = Fixtures.plan()
        val card = PaceCards.of(plan, emptyList())
        assertTrue(card.fromFallback)
        assertEquals(plan.anchor.fallbackTestSec, card.anchorSec)
        // 42:00, which is the row the plan document expects a new runner to start on.
        assertEquals("8:24", formatTime(card.testPaceSec))
    }

    @Test
    fun `the latest valid check-up anchors the card, not the fastest`() {
        val plan = Fixtures.plan()
        val card = PaceCards.of(
            plan,
            listOf(checkUp(36 * 60, day = 1), checkUp(37 * 60, day = 20)),
        )
        assertEquals(37 * 60, card.anchorSec)
        assertEquals(LocalDate(2027, 1, 20), card.anchoredOn)
    }

    /**
     * The whole reason the valid column exists.
     *
     * A check-up run in 34 degrees is a real thing that happened and a terrible thing to
     * price six weeks of training from.
     */
    @Test
    fun `an invalid check-up stays out of the card`() {
        val plan = Fixtures.plan()
        val card = PaceCards.of(
            plan,
            listOf(checkUp(36 * 60, day = 1), checkUp(40 * 60, valid = false, day = 20)),
        )
        assertEquals(36 * 60, card.anchorSec)
    }

    @Test
    fun `a result for another test does not anchor anything`() {
        val plan = Fixtures.plan()
        val benchmark = checkUp(300).copy(testId = "b1k", distanceM = 1000)
        val card = PaceCards.of(plan, listOf(benchmark))
        assertTrue(card.fromFallback)
    }

    @Test
    fun `the previous card is available for the what-just-moved screen`() {
        val plan = Fixtures.plan()
        val tests = listOf(checkUp(42 * 60, day = 1), checkUp(39 * 60 + 20, day = 43))
        val before = PaceCards.before(plan, tests)
        assertNotNull(before)
        assertEquals(42 * 60, before!!.anchorSec)
        assertEquals(39 * 60 + 20, PaceCards.of(plan, tests).anchorSec)
    }
}
