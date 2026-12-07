package com.gowthaman.steady.data

import kotlinx.datetime.LocalDate

/**
 * The on-disk format: file names, headers, and how a row becomes text and back.
 *
 * Deliberately free of I/O. The phone will reach the folder through the Storage Access
 * Framework and the CLI through `java.io.File`, but both come through here, so there is
 * exactly one definition of what these files look like.
 *
 * The `cardio-*` format is not ours. It is Uncomplicated's, reproduced here because Steady
 * appends runs to the same files, and the folder is shared on purpose: a run is one row in
 * one place and both apps read it. Everything with a `run-` prefix is Steady's own.
 */
object CsvFormat {

    const val PLAN_PREFIX = "run-plan-"
    const val PLAN_EXT = ".json"

    /** Uncomplicated's. Read and appended to; never rewritten from here. */
    const val CARDIO_PREFIX = "cardio-"

    const val SLOT_PREFIX = "run-slot-"
    const val TEST_PREFIX = "run-test-"
    const val EVENT_PREFIX = "run-event-"
    const val SETTINGS_FILE = "run-settings.csv"
    const val EXT = ".csv"

    val CARDIO_HEADER = listOf(
        "id", "date", "activity", "duration_sec", "distance", "dist_unit", "notes", "logged_at",
    )
    val SLOT_HEADER = listOf(
        "id", "date", "cardio_id", "plan_id", "phase_id", "week_id", "session_id",
        "status", "felt", "notes", "logged_at",
    )
    val TEST_HEADER = listOf(
        "id", "date", "plan_id", "test_id", "distance_m", "duration_sec", "valid",
        "notes", "logged_at",
    )
    val EVENT_HEADER = listOf(
        "id", "date", "plan_id", "phase_id", "kind", "detail", "logged_at",
    )
    val SETTINGS_HEADER = listOf("key", "value")

    const val SETTINGS_NOTE =
        "Written by the Steady app. Read-only here: the app overwrites this file whenever a " +
            "setting changes, so edits made on a computer will be lost."

    fun monthSuffix(month: YearMonth): String = month.toString()

    fun cardioFile(month: YearMonth): String = CARDIO_PREFIX + monthSuffix(month) + EXT
    fun slotFile(month: YearMonth): String = SLOT_PREFIX + monthSuffix(month) + EXT
    fun testFile(month: YearMonth): String = TEST_PREFIX + monthSuffix(month) + EXT
    fun eventFile(month: YearMonth): String = EVENT_PREFIX + monthSuffix(month) + EXT
    fun planFile(planId: String): String = PLAN_PREFIX + planId + PLAN_EXT

    fun headerFor(fileName: String): List<String>? = when {
        fileName.startsWith(CARDIO_PREFIX) -> CARDIO_HEADER
        fileName.startsWith(SLOT_PREFIX) -> SLOT_HEADER
        fileName.startsWith(TEST_PREFIX) -> TEST_HEADER
        fileName.startsWith(EVENT_PREFIX) -> EVENT_HEADER
        else -> null
    }

    fun parseDate(raw: String): LocalDate? = runCatching { LocalDate.parse(raw.trim()) }.getOrNull()

    /**
     * Sync tools leave "...sync-conflict..." copies beside the original; counting them would
     * double every total, so they are skipped everywhere a folder is read.
     */
    fun isConflictCopy(name: String): Boolean = name.contains("conflict", ignoreCase = true)

    fun isLogFile(name: String, prefix: String): Boolean =
        name.startsWith(prefix) && name.endsWith(EXT) && !isConflictCopy(name)

    fun isPlanFile(name: String): Boolean =
        name.startsWith(PLAN_PREFIX) && name.endsWith(PLAN_EXT) && !isConflictCopy(name)

    // ------------------------------------------------------------------- reading

    fun parseCardio(text: String): List<RunEntry> = parseCsv(text).mapNotNull { r ->
        val date = parseDate(r.str("date")) ?: return@mapNotNull null
        val activity = r.str("activity").trim()
        if (activity.isEmpty()) return@mapNotNull null
        RunEntry(
            id = r.str("id").ifBlank { newRowId() },
            date = date,
            activity = activity,
            durationSec = r.int("duration_sec"),
            distance = r.double("distance"),
            distUnit = r.str("dist_unit", Units.KM).ifBlank { Units.KM },
            notes = r.str("notes"),
            loggedAt = r.long("logged_at"),
        )
    }

    fun parseSlots(text: String): List<SlotLink> = parseCsv(text).mapNotNull { r ->
        val date = parseDate(r.str("date")) ?: return@mapNotNull null
        val session = r.str("session_id").trim()
        if (session.isEmpty()) return@mapNotNull null
        SlotLink(
            id = r.str("id").ifBlank { newRowId() },
            date = date,
            runId = r.str("cardio_id"),
            planId = r.str("plan_id"),
            phaseId = r.str("phase_id"),
            weekId = r.str("week_id"),
            sessionId = session,
            status = LinkStatus.from(r.str("status")),
            felt = r.int("felt"),
            notes = r.str("notes"),
            loggedAt = r.long("logged_at"),
        )
    }

    fun parseTests(text: String): List<TestResult> = parseCsv(text).mapNotNull { r ->
        val date = parseDate(r.str("date")) ?: return@mapNotNull null
        val testId = r.str("test_id").trim()
        if (testId.isEmpty()) return@mapNotNull null
        val duration = r.int("duration_sec")
        if (duration <= 0) return@mapNotNull null
        TestResult(
            id = r.str("id").ifBlank { newRowId() },
            date = date,
            planId = r.str("plan_id"),
            testId = testId,
            distanceM = r.int("distance_m"),
            durationSec = duration,
            // Absent in a file written before the column existed, which reads as valid.
            valid = r.bool("valid", default = true),
            notes = r.str("notes"),
            loggedAt = r.long("logged_at"),
        )
    }

    fun parseEvents(text: String): List<PlanEvent> = parseCsv(text).mapNotNull { r ->
        val date = parseDate(r.str("date")) ?: return@mapNotNull null
        val kind = EventKind.from(r.str("kind")) ?: return@mapNotNull null
        PlanEvent(
            id = r.str("id").ifBlank { newRowId() },
            date = date,
            planId = r.str("plan_id"),
            phaseId = r.str("phase_id"),
            kind = kind,
            detail = r.str("detail"),
            loggedAt = r.long("logged_at"),
        )
    }

    fun parseSettings(text: String): Map<String, String> =
        parseCsv(text).associate { it.str("key").trim() to it.str("value").trim() }

    // ------------------------------------------------------------------- writing

    fun cardioRow(r: RunEntry): String = Csv.row(
        r.id,
        r.date.toString(),
        r.activity,
        r.durationSec.toString(),
        r.distance.fmt(3),
        r.distUnit,
        Csv.clean(r.notes),
        r.loggedAt.toString(),
    )

    fun slotRow(l: SlotLink): String = Csv.row(
        l.id,
        l.date.toString(),
        l.runId,
        l.planId,
        l.phaseId,
        l.weekId,
        l.sessionId,
        l.status.label,
        l.felt.toString(),
        Csv.clean(l.notes),
        l.loggedAt.toString(),
    )

    fun testRow(t: TestResult): String = Csv.row(
        t.id,
        t.date.toString(),
        t.planId,
        t.testId,
        t.distanceM.toString(),
        t.durationSec.toString(),
        t.valid.toString(),
        Csv.clean(t.notes),
        t.loggedAt.toString(),
    )

    fun eventRow(e: PlanEvent): String = Csv.row(
        e.id,
        e.date.toString(),
        e.planId,
        e.phaseId,
        e.kind.label,
        Csv.clean(e.detail),
        e.loggedAt.toString(),
    )

    fun renderSlots(rows: List<SlotLink>): String = buildString {
        appendLine(Csv.row(SLOT_HEADER))
        rows.sortedWith(compareBy({ it.date }, { it.loggedAt })).forEach { appendLine(slotRow(it)) }
    }

    fun renderTests(rows: List<TestResult>): String = buildString {
        appendLine(Csv.row(TEST_HEADER))
        rows.sortedWith(compareBy({ it.date }, { it.loggedAt })).forEach { appendLine(testRow(it)) }
    }

    fun renderEvents(rows: List<PlanEvent>): String = buildString {
        appendLine(Csv.row(EVENT_HEADER))
        rows.sortedWith(compareBy({ it.date }, { it.loggedAt })).forEach { appendLine(eventRow(it)) }
    }

    fun renderCardio(rows: List<RunEntry>): String = buildString {
        appendLine(Csv.row(CARDIO_HEADER))
        rows.sortedWith(compareBy({ it.date }, { it.activity })).forEach { appendLine(cardioRow(it)) }
    }

    fun renderSettings(values: List<Pair<String, String>>): String = buildString {
        appendLine(Csv.row(SETTINGS_HEADER))
        appendLine(Csv.row("_note", SETTINGS_NOTE))
        values.forEach { (k, v) -> appendLine(Csv.row(k, v)) }
    }

    /**
     * Fits one new row into a file whose header may predate a column.
     *
     * Mandatory here rather than merely careful, because two programs append to
     * `cardio-*.csv`. A row written against today's header and appended to a file written
     * against an older one would shift every value past the difference -- a distance landing
     * in the notes column. Columns are addressed by name on the way in, so nothing would
     * complain; the row would just be quietly wrong.
     *
     * Returns null when the file already agrees and a plain append is safe. Otherwise
     * returns the whole file rewritten under a header holding both sets of columns, with
     * [row] appended. Columns the file has and [header] does not are kept rather than
     * dropped, so a column added by a later version survives a write from an older one.
     */
    fun appendAligned(existing: String, header: List<String>, row: String): String? {
        val lines = Csv.lines(existing)
        if (lines.isEmpty()) return null
        val fileHeader = Csv.parse(lines.first()).map { it.trim() }
        if (fileHeader == header) return null

        val merged = header + fileHeader.filterNot { it in header }
        val body = lines.drop(1).map { Csv.row(align(Csv.parse(it), fileHeader, merged)) }
        val fitted = Csv.row(align(Csv.parse(row), header, merged))
        return (listOf(Csv.row(merged)) + body + fitted).joinToString("\n", postfix = "\n")
    }

    /** One record moved from [from]'s column order into [to]'s, blank-filling the rest. */
    private fun align(values: List<String>, from: List<String>, to: List<String>): List<String> =
        to.map { column ->
            val i = from.indexOf(column)
            if (i >= 0 && i < values.size) values[i] else ""
        }
}
