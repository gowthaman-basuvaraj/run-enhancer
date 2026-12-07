package com.gowthaman.steady

import com.gowthaman.steady.data.Csv
import com.gowthaman.steady.data.CsvFormat
import com.gowthaman.steady.data.DocumentStore
import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.Plans
import com.gowthaman.steady.data.Repo
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Units
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** A [DocumentStore] in a map, so the folder logic can be tested without a folder. */
class MemoryStore : DocumentStore {
    val files = LinkedHashMap<String, String>()
    override fun list(): List<String> = files.keys.toList()
    override fun read(name: String): String? = files[name]
    override fun write(name: String, text: String) { files[name] = text }
    override fun append(name: String, text: String) { files[name] = (files[name] ?: "") + text }
    override fun delete(name: String) { files.remove(name) }
}

/**
 * Switching, archiving and deleting plans.
 *
 * Delete is the only irreversible thing in the app, and the thing it must not do is take the
 * running with it. That is the test at the bottom.
 */
class PlansTest {

    private val day = LocalDate(2027, 3, 1)

    private fun event(planId: String, kind: EventKind, at: Long) = PlanEvent(
        id = "e$at",
        date = day,
        planId = planId,
        phaseId = "p0",
        kind = kind,
        loggedAt = at,
    )

    @Test
    fun `the most recently installed plan is the one being run`() {
        val plans = listOf(Fixtures.plan())
        val events = listOf(event("sub6-10k", EventKind.INSTALL, 1))
        assertEquals("sub6-10k", Plans.active(plans, events)?.id)
    }

    @Test
    fun `an archived plan steps aside`() {
        val plans = listOf(Fixtures.plan())
        val events = listOf(
            event("sub6-10k", EventKind.INSTALL, 1),
            event("sub6-10k", EventKind.RETIRE, 2),
        )
        assertTrue(Plans.isArchived("sub6-10k", events))
        assertNull(Plans.active(plans, events))
    }

    /** Latest wins, which is what makes archive and restore one rule rather than two. */
    @Test
    fun `installing again brings an archived plan back`() {
        val plans = listOf(Fixtures.plan())
        val events = listOf(
            event("sub6-10k", EventKind.INSTALL, 1),
            event("sub6-10k", EventKind.RETIRE, 2),
            event("sub6-10k", EventKind.INSTALL, 3),
        )
        assertFalse(Plans.isArchived("sub6-10k", events))
        assertEquals("sub6-10k", Plans.active(plans, events)?.id)
    }

    @Test
    fun `a plan file nobody installed still counts`() {
        // Dropped into the folder by hand, or by a sync client. Refusing to run it would be
        // pedantry about a row in a CSV.
        assertEquals("sub6-10k", Plans.active(listOf(Fixtures.plan()), emptyList())?.id)
    }

    @Test
    fun `archiving writes an event and touches nothing else`() {
        val store = MemoryStore()
        val repo = Repo(store)
        val plan = Fixtures.plan()
        repo.installPlan(plan, Fixtures.planText())
        repo.addRun(run("r1"))
        repo.archivePlan(plan, day)

        assertTrue(store.files.containsKey(CsvFormat.planFile(plan.id)))
        assertTrue(store.files.keys.any { it.startsWith(CsvFormat.CARDIO_PREFIX) })
        assertTrue(Plans.isArchived(plan.id, repo.log().events))
        assertEquals(1, repo.log().runs.size)
    }

    /**
     * The runs happened; the plan did not.
     *
     * Everything Steady recorded about the plan goes, and every kilometre stays -- including
     * in Uncomplicated, which reads the same cardio file and knows nothing about plans.
     */
    @Test
    fun `deleting a plan keeps the runs and removes the records`() {
        val store = MemoryStore()
        val repo = Repo(store)
        val plan = Fixtures.plan()
        repo.installPlan(plan, Fixtures.planText())

        repo.addRun(run("r1"))
        repo.addRun(run("r2"))
        repo.addLink(link("l1", "r1", plan.id))
        repo.addLink(link("l2", "r2", "another-plan"))
        repo.addTest(testResult("t1", plan.id))
        repo.addEvent(event(plan.id, EventKind.INSTALL, 1))

        val removed = repo.deletePlan(plan.id)

        assertEquals("one link, one test, one event", 3, removed)
        assertFalse(store.files.containsKey(CsvFormat.planFile(plan.id)))

        val after = repo.log()
        assertEquals("both runs survive", 2, after.runs.size)
        assertEquals("the other plan's link survives", listOf("l2"), after.links.map { it.id })
        assertTrue(after.tests.isEmpty())
        assertTrue(after.events.isEmpty())
    }

    @Test
    fun `deleting empties a month file rather than leaving a lone header`() {
        val store = MemoryStore()
        val repo = Repo(store)
        repo.addLink(link("l1", "r1", "sub6-10k"))
        assertTrue(store.files.keys.any { it.startsWith(CsvFormat.SLOT_PREFIX) })

        repo.deletePlan("sub6-10k")
        assertTrue(
            "an empty month file is noise in a synced folder",
            store.files.keys.none { it.startsWith(CsvFormat.SLOT_PREFIX) },
        )
    }

    @Test
    fun `a row for another plan is never touched by a delete`() {
        val store = MemoryStore()
        val repo = Repo(store)
        repo.addLink(link("keep", "r1", "other"))
        repo.addLink(link("drop", "r2", "sub6-10k"))
        repo.deletePlan("sub6-10k")

        val remaining = repo.log().links
        assertEquals(listOf("keep"), remaining.map { it.id })
        // And the file still parses: the header survived the rewrite.
        val file = store.files.entries.first { it.key.startsWith(CsvFormat.SLOT_PREFIX) }
        assertEquals(CsvFormat.SLOT_HEADER, Csv.parse(Csv.lines(file.value).first()))
    }

    @Test
    fun `plans are listed with the running one first and the archived ones last`() {
        val plan = Fixtures.plan()
        val ordered = Plans.ordered(listOf(plan), listOf(event(plan.id, EventKind.RETIRE, 1)))
        assertEquals(listOf(plan.id), ordered.map { it.id })
    }

    // ------------------------------------------------------------------ helpers

    private fun run(id: String) = RunEntry(
        id = id,
        date = day,
        activity = Units.RUN,
        durationSec = 1800,
        distance = 5.0,
        distUnit = Units.KM,
    )

    private fun link(id: String, runId: String, planId: String) = SlotLink(
        id = id,
        date = day,
        runId = runId,
        planId = planId,
        phaseId = "p1",
        weekId = "p1w1",
        sessionId = "l40",
        status = LinkStatus.DONE,
    )

    private fun testResult(id: String, planId: String) = TestResult(
        id = id,
        date = day,
        planId = planId,
        testId = "t5k",
        distanceM = 5000,
        durationSec = 2400,
    )
}
