package com.gowthaman.steady.data

import kotlinx.datetime.LocalDate

/** A plan file in the folder, with whatever was wrong with it. */
data class InstalledPlan(
    val fileName: String,
    val plan: Plan?,
    val problems: List<String> = emptyList(),
    val warnings: List<String> = emptyList(),
)

/** Everything the folder has to say, read once. */
data class Log(
    val runs: List<RunEntry> = emptyList(),
    val links: List<SlotLink> = emptyList(),
    val tests: List<TestResult> = emptyList(),
    val events: List<PlanEvent> = emptyList(),
) {
    val runsById: Map<String, RunEntry> by lazy { runs.associateBy { it.id } }

    fun forPlan(planId: String): Log = Log(
        runs = runs,
        links = links.filter { it.planId == planId },
        tests = tests.filter { it.planId == planId },
        events = events.filter { it.planId == planId },
    )
}

/**
 * The folder, as records.
 *
 * Reads are whole-folder and cheap enough to do on every command: a year of training at
 * twelve runs a month is under two hundred rows. Writes are appends of a single row, which
 * is a far smaller window for a sync client to trip over than rewriting a month -- the one
 * exception is [remove], which has to rewrite.
 *
 * Nothing here interprets. A run is a run; whether it was this week's long run is
 * [com.gowthaman.steady.logic.PlanState]'s business.
 */
class Repo(private val store: DocumentStore) {

    // ------------------------------------------------------------------ plans

    fun plans(): List<InstalledPlan> =
        store.list().filter { CsvFormat.isPlanFile(it) }.sorted().map { name ->
            val text = store.read(name)
                ?: return@map InstalledPlan(name, null, listOf("Cannot read the file."))
            when (val parsed = PlanJson.parse(text)) {
                is Parsed.Ok -> InstalledPlan(name, parsed.value, warnings = parsed.warnings)
                is Parsed.Failed -> InstalledPlan(name, null, parsed.problems)
            }
        }

    fun plan(id: String): Plan? = plans().firstOrNull { it.plan?.id == id }?.plan

    /**
     * Writes the plan file exactly as given.
     *
     * The original text rather than a re-serialization of the parsed object, because the
     * file is a document somebody wrote and its comments-in-descriptions, field order and
     * formatting are theirs. Steady reads plans; it does not reformat them.
     */
    fun installPlan(plan: Plan, text: String) {
        store.write(CsvFormat.planFile(plan.id), text)
    }

    // ------------------------------------------------------------------- log

    /**
     * One listing, four kinds of file.
     *
     * The listing is asked for once rather than once per prefix: on Android every
     * [DocumentStore.list] is a content-provider query over the whole folder, and four of
     * them to read four kinds of row is three queries of pure latency on the screen a user
     * is waiting at.
     */
    fun log(): Log {
        val names = store.list()
        return Log(
            runs = readAll(names, CsvFormat.CARDIO_PREFIX, CsvFormat::parseCardio)
                .filter { it.activity.equals(Units.RUN, ignoreCase = true) || it.distanceKm != null },
            links = readAll(names, CsvFormat.SLOT_PREFIX, CsvFormat::parseSlots),
            tests = readAll(names, CsvFormat.TEST_PREFIX, CsvFormat::parseTests),
            events = readAll(names, CsvFormat.EVENT_PREFIX, CsvFormat::parseEvents),
        )
    }

    private fun <T> readAll(
        names: List<String>,
        prefix: String,
        parse: (String) -> List<T>,
    ): List<T> =
        names
            .filter { CsvFormat.isLogFile(it, prefix) }
            .sorted()
            .flatMap { name -> store.read(name)?.let(parse) ?: emptyList() }

    // ---------------------------------------------------------------- writing

    fun addRun(entry: RunEntry) {
        appendRow(CsvFormat.cardioFile(month(entry.date)), CsvFormat.CARDIO_HEADER, CsvFormat.cardioRow(entry))
    }

    fun addLink(link: SlotLink) {
        appendRow(CsvFormat.slotFile(month(link.date)), CsvFormat.SLOT_HEADER, CsvFormat.slotRow(link))
    }

    fun addTest(result: TestResult) {
        appendRow(CsvFormat.testFile(month(result.date)), CsvFormat.TEST_HEADER, CsvFormat.testRow(result))
    }

    fun addEvent(event: PlanEvent) {
        appendRow(CsvFormat.eventFile(month(event.date)), CsvFormat.EVENT_HEADER, CsvFormat.eventRow(event))
    }

    fun writeSettings(values: List<Pair<String, String>>) {
        store.write(CsvFormat.SETTINGS_FILE, CsvFormat.renderSettings(values))
    }

    fun settings(): Map<String, String> =
        store.read(CsvFormat.SETTINGS_FILE)?.let(CsvFormat::parseSettings) ?: emptyMap()

    /**
     * Appends one row, aligning it to the file's header first when they disagree.
     *
     * The alignment is not optional for `cardio-*`: two programs append to those files, and
     * a row written against a newer header would shift every value past the difference.
     */
    private fun appendRow(file: String, header: List<String>, row: String) {
        val existing = store.read(file)
        if (existing.isNullOrBlank()) {
            store.write(file, Csv.row(header) + "\n" + row + "\n")
            return
        }
        val rewritten = CsvFormat.appendAligned(existing, header, row)
        if (rewritten != null) {
            store.write(file, rewritten)
        } else {
            val separator = if (existing.endsWith("\n")) "" else "\n"
            store.append(file, separator + row + "\n")
        }
    }

    /**
     * Puts a plan aside without losing a day of its history.
     *
     * Writes a retire event and nothing else. The file stays, the runs stay, the check-ups
     * stay -- all that changes is that it stops being the plan the folder is running. The
     * sub-6 block you finished in March is worth keeping; it is just not what you are doing
     * in April.
     */
    fun archivePlan(plan: Plan, on: LocalDate, note: String = "") {
        addEvent(
            PlanEvent(
                id = newRowId(),
                date = on,
                planId = plan.id,
                phaseId = plan.phases.first().id,
                kind = EventKind.RETIRE,
                detail = note,
                loggedAt = nowMillis(),
            )
        )
    }

    /** Brings an archived plan back, or makes an older one current again. */
    fun activatePlan(plan: Plan, on: LocalDate, note: String = "") {
        addEvent(
            PlanEvent(
                id = newRowId(),
                date = on,
                planId = plan.id,
                phaseId = plan.phases.first().id,
                kind = EventKind.INSTALL,
                detail = note,
                loggedAt = nowMillis(),
            )
        )
    }

    /**
     * Removes a plan and everything Steady recorded about it. Keeps the runs.
     *
     * The distinction is the whole design of this function: the plan did not happen, but
     * the running did. Deleting a plan takes out its file, its slot links, its check-up
     * results and its decisions; the `cardio-*` rows are left exactly where they are, so
     * the kilometres stay in the folder and in Uncomplicated, orphaned but true.
     *
     * Irreversible, and the only operation here that is. Archiving is almost always what
     * somebody actually wants -- see [archivePlan].
     */
    fun deletePlan(planId: String): Int {
        var removed = 0
        store.delete(CsvFormat.planFile(planId))

        removed += purge(CsvFormat.SLOT_PREFIX, CsvFormat.SLOT_HEADER, "plan_id", planId)
        removed += purge(CsvFormat.TEST_PREFIX, CsvFormat.TEST_HEADER, "plan_id", planId)
        removed += purge(CsvFormat.EVENT_PREFIX, CsvFormat.EVENT_HEADER, "plan_id", planId)
        return removed
    }

    /** Rewrites every month of one kind of file, dropping rows whose [column] is [value]. */
    private fun purge(prefix: String, header: List<String>, column: String, value: String): Int {
        var removed = 0
        store.list().filter { CsvFormat.isLogFile(it, prefix) }.forEach { name ->
            val text = store.read(name) ?: return@forEach
            val lines = Csv.lines(text)
            if (lines.isEmpty()) return@forEach
            val fileHeader = Csv.parse(lines.first()).map { it.trim() }
            val index = fileHeader.indexOf(column)
            if (index < 0) return@forEach
            val kept = lines.drop(1).filterNot { line ->
                Csv.parse(line).getOrNull(index) == value
            }
            removed += (lines.size - 1) - kept.size
            if (kept.size == lines.size - 1) return@forEach
            if (kept.isEmpty()) {
                // An empty month file is noise in a synced folder. The header alone says
                // nothing that its absence does not.
                store.delete(name)
            } else {
                store.write(name, (listOf(lines.first()) + kept).joinToString("\n", postfix = "\n"))
            }
        }
        return removed
    }

    /**
     * Deletes one row by id, which is what undo is.
     *
     * Rewrites the month, because there is no such thing as un-appending a line. Only ever
     * applied to Steady's own files: a `cardio-*` row may have been written by Uncomplicated
     * and is never rewritten from here -- [removeRun] deletes it only when the row is one
     * Steady wrote, which is why it takes the whole entry rather than an id.
     */
    fun remove(id: String, date: LocalDate, prefix: String) {
        val file = when (prefix) {
            CsvFormat.SLOT_PREFIX -> CsvFormat.slotFile(month(date))
            CsvFormat.TEST_PREFIX -> CsvFormat.testFile(month(date))
            CsvFormat.EVENT_PREFIX -> CsvFormat.eventFile(month(date))
            else -> return
        }
        val text = store.read(file) ?: return
        val lines = Csv.lines(text)
        if (lines.isEmpty()) return
        val kept = lines.drop(1).filterNot { Csv.parse(it).firstOrNull() == id }
        store.write(file, (listOf(lines.first()) + kept).joinToString("\n", postfix = "\n"))
    }

    /** Removes a run row. Rewrites the month file, so only call it for rows Steady wrote. */
    fun removeRun(entry: RunEntry) {
        val file = CsvFormat.cardioFile(month(entry.date))
        val text = store.read(file) ?: return
        val lines = Csv.lines(text)
        if (lines.isEmpty()) return
        val kept = lines.drop(1).filterNot { Csv.parse(it).firstOrNull() == entry.id }
        store.write(file, (listOf(lines.first()) + kept).joinToString("\n", postfix = "\n"))
    }

    private fun month(date: LocalDate) = YearMonth.from(date)
}
