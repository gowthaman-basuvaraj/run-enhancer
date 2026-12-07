package com.gowthaman.steady

import com.gowthaman.steady.data.Csv
import com.gowthaman.steady.data.CsvFormat
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.Units
import com.gowthaman.steady.data.parseCsv
import kotlinx.datetime.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The file format, including the part that exists because two apps share a folder.
 *
 * [CsvFormat.appendAligned] is the one with teeth: Steady appends runs to Uncomplicated's
 * `cardio-*.csv`, and a row written against a header the file does not have would shift
 * every value past the difference. Columns are addressed by name on the way in, so nothing
 * would complain -- the row would just be quietly wrong.
 */
class CsvTest {

    private val run = RunEntry(
        id = "abc123",
        date = LocalDate(2027, 1, 16),
        activity = Units.RUN,
        durationSec = 2360,
        distance = 7.24,
        distUnit = Units.KM,
        notes = "windy, and a dog",
        loggedAt = 1_700_000_000_000,
    )

    @Test
    fun `a run round-trips`() {
        val text = CsvFormat.renderCardio(listOf(run))
        assertEquals(listOf(run), CsvFormat.parseCardio(text))
    }

    @Test
    fun `a link round-trips`() {
        val link = SlotLink(
            id = "l1",
            date = LocalDate(2027, 1, 16),
            runId = run.id,
            planId = "sub6-10k",
            phaseId = "p2",
            weekId = "p2w3",
            sessionId = "s2x12",
            status = LinkStatus.PARTIAL,
            felt = 4,
            notes = "cut the last block",
            loggedAt = 1_700_000_000_000,
        )
        assertEquals(listOf(link), CsvFormat.parseSlots(CsvFormat.renderSlots(listOf(link))))
    }

    @Test
    fun `a comma in a note does not become a column`() {
        val text = CsvFormat.renderCardio(listOf(run.copy(notes = "cold, dark, fine")))
        assertEquals("cold, dark, fine", CsvFormat.parseCardio(text).single().notes)
        assertEquals(CsvFormat.CARDIO_HEADER.size, Csv.parse(Csv.lines(text)[1]).size)
    }

    @Test
    fun `a newline in a note never reaches the file`() {
        val text = CsvFormat.renderCardio(listOf(run.copy(notes = "first\nsecond")))
        assertEquals(2, Csv.lines(text).size)
        assertEquals("first second", CsvFormat.parseCardio(text).single().notes)
    }

    @Test
    fun `an agreeing header needs no rewrite`() {
        val existing = CsvFormat.renderCardio(listOf(run))
        assertNull(
            CsvFormat.appendAligned(existing, CsvFormat.CARDIO_HEADER, CsvFormat.cardioRow(run))
        )
    }

    /**
     * The failure this function exists to prevent.
     *
     * A file written before `notes` existed, appended to with a row that has one. Without
     * alignment the distance would land in the wrong column of every subsequent read.
     */
    @Test
    fun `appending to an older header realigns instead of shifting values`() {
        val oldHeader = listOf("id", "date", "activity", "duration_sec", "distance", "dist_unit")
        val existing = buildString {
            appendLine(Csv.row(oldHeader))
            appendLine(Csv.row("old1", "2026-12-01", "Run", "1800", "5.000", "km"))
        }

        val rewritten = CsvFormat.appendAligned(
            existing,
            CsvFormat.CARDIO_HEADER,
            CsvFormat.cardioRow(run),
        )
        assertTrue("the headers differ, so a rewrite was due", rewritten != null)

        val rows = CsvFormat.parseCardio(rewritten!!)
        assertEquals(2, rows.size)
        assertEquals(5.0, rows[0].distance, 0.0001)
        assertEquals("", rows[0].notes)
        assertEquals(7.24, rows[1].distance, 0.0001)
        assertEquals("windy, and a dog", rows[1].notes)
    }

    @Test
    fun `a column this version does not know about survives the rewrite`() {
        val newerHeader = CsvFormat.CARDIO_HEADER + "shoes"
        val existing = buildString {
            appendLine(Csv.row(newerHeader))
            appendLine(Csv.row(CsvFormat.cardioRow(run), "Pegasus"))
        }
        val rewritten = CsvFormat.appendAligned(
            existing,
            CsvFormat.CARDIO_HEADER,
            CsvFormat.cardioRow(run.copy(id = "second")),
        )
        // Nothing to realign here: the file simply has more columns than we write.
        if (rewritten != null) {
            assertTrue("shoes must not be dropped", rewritten.contains("shoes"))
        }
    }

    @Test
    fun `a sync conflict copy is never counted`() {
        assertTrue(CsvFormat.isLogFile("run-slot-2027-01.csv", CsvFormat.SLOT_PREFIX))
        assertTrue(
            !CsvFormat.isLogFile(
                "run-slot-2027-01.sync-conflict-20270116.csv",
                CsvFormat.SLOT_PREFIX,
            )
        )
    }

    @Test
    fun `a row with an unreadable date is skipped rather than failing the file`() {
        val text = buildString {
            appendLine(Csv.row(CsvFormat.CARDIO_HEADER))
            appendLine(Csv.row("bad", "not-a-date", "Run", "1800", "5", "km", "", "0"))
            appendLine(CsvFormat.cardioRow(run))
        }
        assertEquals(listOf("abc123"), CsvFormat.parseCardio(text).map { it.id })
    }

    @Test
    fun `an empty file reads as nothing, not as a crash`() {
        assertEquals(emptyList<RunEntry>(), CsvFormat.parseCardio(""))
        assertEquals(emptyList<Any>(), parseCsv(""))
    }

    @Test
    fun `file names carry the month`() {
        val january = com.gowthaman.steady.data.YearMonth(2027, 1)
        assertEquals("cardio-2027-01.csv", CsvFormat.cardioFile(january))
        assertEquals("run-slot-2027-01.csv", CsvFormat.slotFile(january))
        assertEquals("run-plan-sub6-10k.json", CsvFormat.planFile("sub6-10k"))
    }
}
