package com.gowthaman.steady

import com.gowthaman.steady.data.PlanFile
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.logic.Creator
import com.gowthaman.steady.logic.Demo
import com.gowthaman.steady.logic.PlanBuilder
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The creator's form, which is the part of the plan creator that is not a window.
 *
 * The desktop app draws these fields and a web page can draw the same ones later, so the
 * rules about what is a usable answer belong here rather than in either. What is tested is
 * the form's behaviour, not the method: every number that matters comes out of
 * [PlanBuilder], which has its own tests.
 */
class CreatorTest {

    private val good = Creator.Draft(
        goalDistance = "10k",
        goalPace = "6:00",
        checkUp = "35:00",
        runsPerWeek = "3",
        longRun = "45",
        id = "sub60-10k",
        name = "Ten under sixty",
    )

    @Test
    fun `a complete draft produces a plan that validates`() {
        val review = Creator.review(good, today = "2027-01-04")
        assertTrue(review.problems.joinToString("; "), review.problems.isEmpty())
        assertTrue("not ready", review.ready)
        val plan = assertNotNull(review.plan).let { review.plan!! }
        assertEquals("sub60-10k", plan.id)
        assertEquals(1, plan.trainingPhases.size)
        assertEquals(6, review.phase!!.weeks.size)
    }

    /**
     * A half-filled form is a normal state, not an error state. Nothing is offered for
     * writing until every answer is usable, and until then the fields say what is wrong.
     */
    @Test
    fun `an incomplete draft offers nothing to write`() {
        val review = Creator.review(Creator.Draft())
        assertNull(review.plan)
        assertTrue(!review.ready)
        assertTrue("the empty check-up should be flagged", !review.fields.first { it.key == "checkUp" }.ok)
        assertTrue("the goal is already answered", review.fields.first { it.key == "goalDistance" }.ok)
    }

    @Test
    fun `each answer is judged on its own`() {
        val review = Creator.review(good.copy(runsPerWeek = "9", goalPace = "nonsense"))
        val bad = review.fields.filter { !it.ok }.map { it.key }.toSet()
        assertEquals(setOf("goalPace", "runsPerWeek"), bad)
    }

    /** A name is the one answer that can be left alone, because the goal already says it. */
    @Test
    fun `a plan with no name given is named after its goal`() {
        val plan = Creator.review(good.copy(name = "")).plan!!
        assertEquals("10 km under 1:00:00", plan.name)
    }

    /** The id becomes a file name, so it may only contain things a file name can hold. */
    @Test
    fun `the id is reduced to something that can be a file name`() {
        assertEquals("sub-6-10k", Creator.slug("Sub 6 (10K)!"))
        assertEquals("", Creator.slug("   "))
        val plan = Creator.review(good.copy(id = "Sub 6:00 / 10K")).plan!!
        assertEquals("sub-6-00-10k", plan.id)
        assertEquals("sub-6-00-10k${PlanFile.EXTENSION}", Creator.fileName(plan))
    }

    /**
     * The window and the terminal write the same bytes.
     *
     * Both go through [PlanBuilder] and [PlanJson], and this is the assertion that keeps
     * them doing so: a creator with its own idea of what a plan file looks like is a second
     * implementation of the format.
     */
    @Test
    fun `what the form writes is what the method writes`() {
        val fromForm = Creator.review(good, today = "2027-01-04").plan!!
        val byHand = PlanBuilder.addBlock(
            plan = PlanBuilder.newPlan(
                id = "sub60-10k",
                name = "Ten under sixty",
                goalDistanceM = 10_000,
                goalPaceSecPerKm = 360,
                anchorTestSec = 2100,
                runsPerWeek = 3,
                createdOn = "2027-01-04",
            ),
            anchorTestSec = 2100,
            runsPerWeek = 3,
            longRunStartMin = 45,
        )
        assertEquals(PlanJson.render(byHand), Creator.render(fromForm))
    }

    @Test
    fun `the preview says what the block is, and agrees with the plan`() {
        val review = Creator.review(good)
        val lines = Creator.describe(review.plan!!, review.phase!!)
        val text = lines.joinToString("\n")
        assertTrue(text, lines.first() == "Ten under sixty")
        assertTrue(text, text.contains("Block"))
        assertTrue(text, text.contains("Weeks"))
        assertTrue(text, text.contains("Gate"))
        // The paces shown are the ones the plan will resolve, from the check-up just typed.
        assertTrue(text, text.contains("Paces   from 35:00"))
    }

    /** The preview is read by somebody who has not learnt a vocabulary. */
    @Test
    fun `the preview uses no jargon`() {
        val review = Creator.review(good)
        val text = Creator.describe(review.plan!!, review.phase!!).joinToString("\n").lowercase()
        listOf("interval", "tempo", "threshold", "fartlek", "vo2", "lactate").forEach {
            assertTrue("the preview says \"$it\"", !text.contains(it))
        }
    }

    // ------------------------------------------------------------------ the next block

    private fun seeded() = Creator.review(good, today = "2027-01-04").plan!!

    @Test
    fun `the next block takes the next theme off the ladder`() {
        val plan = seeded()
        val review = Creator.reviewBlock(plan, Creator.BlockDraft(checkUp = "33:00"))
        assertTrue(review.ready)
        assertEquals(2, review.plan!!.trainingPhases.size)
        assertEquals(
            PlanBuilder.nextTheme(plan),
            review.plan!!.trainingPhases.last().theme,
        )
        assertTrue(
            review.fields.first { it.key == "theme" }.help.isNotBlank(),
        )
    }

    /** Left empty, the long run carries on from where the last block left it. */
    @Test
    fun `the long run defaults to what the plan already asks for`() {
        val plan = seeded()
        val suggested = PlanBuilder.suggestedLongRun(plan)
        val blank = Creator.reviewBlock(plan, Creator.BlockDraft(checkUp = "33:00", longRun = ""))
        val given = Creator.reviewBlock(
            plan,
            Creator.BlockDraft(checkUp = "33:00", longRun = suggested.toString()),
        )
        assertEquals(PlanJson.render(given.plan!!), PlanJson.render(blank.plan!!))
    }

    @Test
    fun `a block with no check-up offers nothing to write`() {
        val review = Creator.reviewBlock(seeded(), Creator.BlockDraft(checkUp = ""))
        assertNull(review.plan)
        assertTrue(!review.fields.first { it.key == "checkUp" }.ok)
    }

    /**
     * A plan the creator writes has to be one somebody can finish.
     *
     * The same bar the hand-written plans are held to. It is the slowest test here and the
     * only one that would have caught a block whose gate cannot be met.
     */
    @Test
    fun `a plan grown through the form can be completed`() {
        var plan = seeded()
        var anchor = 2100
        repeat(PlanBuilder.THEME_ORDER.size - 1) { i ->
            val review = Creator.reviewBlock(
                plan,
                Creator.BlockDraft(checkUp = formatted(anchor), runsPerWeek = "3"),
            )
            assertTrue(review.problems.joinToString("; "), review.ready)
            plan = review.plan!!
            anchor = PlanBuilder.gateFor(anchor, i)
        }
        val parsed = PlanJson.parse(PlanJson.render(plan))
        assertTrue("$parsed", parsed is Parsed.Ok)

        Demo.Effort.entries.forEach { effort ->
            val result = Demo.history(plan, LocalDate(2027, 1, 4), weeks = 80, effort = effort, seed = 3)
            assertNull(
                "${effort.label} could not finish a plan the form wrote: ${result.stoppedEarly}",
                result.stoppedEarly,
            )
        }
    }

    @Test
    fun `themes are named in words rather than in capitals`() {
        assertEquals("Easy base", Creator.themeLabel(Theme.EASY_BASE))
    }

    private fun formatted(seconds: Int): String =
        "${seconds / 60}:${(seconds % 60).toString().padStart(2, '0')}"
}
