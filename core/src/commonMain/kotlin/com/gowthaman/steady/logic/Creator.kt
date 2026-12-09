package com.gowthaman.steady.logic

import com.gowthaman.steady.data.Phase
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanFile
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.data.WeekKind
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.data.parseDistanceKm
import com.gowthaman.steady.data.parseTime

/**
 * The plan creator, as a form: the questions, what is wrong with the answers, and what the
 * plan would be if they were right.
 *
 * Writing a plan is not something to do on a phone. It is six decisions about the next six
 * months, taken sitting down, with the method next to you -- so the creator lives off the
 * phone, and this is the part of it that is not a window. The desktop app draws these
 * fields; a web page can draw the same ones later; `steady create` asks them one at a time
 * on a terminal. All three get the same answers because all three ask [review].
 *
 * Nothing here decides anything about training. Every number that matters comes out of
 * [PlanBuilder], which is a transcription of `docs/plan-method.md`. This type's whole job is
 * to turn what somebody typed into the arguments that function already takes, and to say
 * plainly what is not yet usable.
 */
object Creator {

    /**
     * The six answers, as typed.
     *
     * Strings rather than numbers because a half-filled form is a normal state: somebody
     * typing "4" into a pace field has not yet typed anything wrong, and a model that can
     * only hold valid values has to pretend otherwise.
     */
    data class Draft(
        val goalDistance: String = "10k",
        val goalPace: String = "6:00",
        val checkUp: String = "",
        val runsPerWeek: String = "3",
        val longRun: String = "40",
        val id: String = "",
        val name: String = "",
    )

    /** What to ask when the plan already exists and the next block is being written. */
    data class BlockDraft(
        val checkUp: String = "",
        val runsPerWeek: String = "3",
        val longRun: String = "",
        val theme: Theme? = null,
    )

    /** One question, and what is wrong with the answer to it. */
    data class Field(
        val key: String,
        val label: String,
        val help: String,
        val problem: String? = null,
    ) {
        val ok: Boolean get() = problem == null
    }

    /**
     * What the form knows at this moment.
     *
     * [plan] is null until every answer is usable. That is the only gate: a creator that
     * offers to write something while a field is still wrong is offering to write a guess.
     */
    data class Review(
        val fields: List<Field>,
        val plan: Plan? = null,
        /** The block just added, which is what the preview is about. */
        val phase: Phase? = null,
        /** The check-up the block was priced from, for the preview to show. */
        val anchorSec: Int? = null,
        /** Anything the plan validator says, which should be nothing. */
        val problems: List<String> = emptyList(),
    ) {
        val ready: Boolean get() = plan != null && problems.isEmpty()
    }

    // ------------------------------------------------------------------ new plan

    fun review(draft: Draft, today: String? = null): Review {
        val fields = ArrayList<Field>()

        val distanceM = parseDistanceKm(draft.goalDistance)?.let { (it * 1000).toInt() }
            ?.takeIf { it in 1500..100_000 }
        fields += Field(
            key = "goalDistance",
            label = "What are you training for?",
            help = "A distance you can go and run: 5k, 10k, 21.1k.",
            problem = if (distanceM == null) "Try 5k, 10k, 21.1k, or 1500m." else null,
        )

        val pace = parseTime(draft.goalPace)?.takeIf { it in 150..900 }
        fields += Field(
            key = "goalPace",
            label = "At what pace?",
            help = if (distanceM != null && pace != null) {
                "That is ${Ladders.label(distanceM)} in ${formatTime(distanceM * pace / 1000)}."
            } else {
                "Minutes and seconds per kilometre, as mm:ss."
            },
            problem = if (pace == null) "A pace between 2:30 and 15:00 per kilometre." else null,
        )

        val anchorLabel = Ladders.label(if (distanceM != null && distanceM <= 5000) distanceM else 5000)
        val anchorSec = parseTime(draft.checkUp)?.takeIf { it > 0 }
        fields += Field(
            key = "checkUp",
            label = "Your most recent check-up over $anchorLabel",
            help = "As mm:ss. If you have not run one, guess honestly: the first check-up " +
                "in the plan replaces it and re-prices every session.",
            problem = if (anchorSec == null) "A time, as mm:ss." else null,
        )

        val runs = draft.runsPerWeek.trim().toIntOrNull()?.takeIf { it in 2..5 }
        fields += Field(
            key = "runsPerWeek",
            label = "How many runs a week can you actually do?",
            help = "Two is a complete week and the third is the difference between this " +
                "taking eight months and eleven. Be honest rather than hopeful.",
            problem = if (runs == null) "Between 2 and 5." else null,
        )

        val longRun = draft.longRun.trim().toIntOrNull()?.takeIf { it in 20..180 }
        fields += Field(
            key = "longRun",
            label = "How long is your long run now, in minutes?",
            help = "What you can comfortably do today, not what you would like to.",
            problem = if (longRun == null) "Between 20 and 180 minutes." else null,
        )

        val id = slug(draft.id)
        fields += Field(
            key = "id",
            label = "A short id",
            help = "It becomes the file name: $id${PlanFile.EXTENSION}".takeIf { id.isNotEmpty() }
                ?: "Letters and dashes. It becomes the file name.",
            problem = if (id.isEmpty()) "Letters and dashes, at least one." else null,
        )

        val name = draft.name.trim().ifBlank {
            if (distanceM != null && pace != null) {
                "${Ladders.label(distanceM)} under ${formatTime(distanceM * pace / 1000)}"
            } else {
                ""
            }
        }
        fields += Field(
            key = "name",
            label = "And a name for it",
            help = if (draft.name.isBlank() && name.isNotEmpty()) {
                "Left empty, it will be called \"$name\"."
            } else {
                "What you will see at the top of the app every morning."
            },
        )

        if (distanceM == null || pace == null || anchorSec == null || runs == null ||
            longRun == null || id.isEmpty() || name.isEmpty()
        ) {
            return Review(fields)
        }

        val built = runCatching {
            val seed = PlanBuilder.newPlan(
                id = id,
                name = name,
                goalDistanceM = distanceM,
                goalPaceSecPerKm = pace,
                anchorTestSec = anchorSec,
                runsPerWeek = runs,
                createdOn = today,
            )
            PlanBuilder.addBlock(
                plan = seed,
                anchorTestSec = anchorSec,
                runsPerWeek = runs,
                longRunStartMin = longRun,
            )
        }
        return finish(fields, built, anchorSec)
    }

    // ---------------------------------------------------------------- next block

    /**
     * The next six weeks of a plan that already exists, priced from the check-up just run.
     *
     * The theme is not asked for by default. The order of the ladder *is* the method: each
     * block needs the one below it, and skipping to goal pace because the target is exciting
     * is the commonest way a self-written plan ends in a calf tear.
     */
    fun reviewBlock(plan: Plan, draft: BlockDraft): Review {
        val fields = ArrayList<Field>()
        val theme = draft.theme ?: PlanBuilder.nextTheme(plan)
        val suggestedLong = PlanBuilder.suggestedLongRun(plan)

        val anchorSec = parseTime(draft.checkUp)?.takeIf { it > 0 }
        fields += Field(
            key = "checkUp",
            label = "The check-up you have just run",
            help = "Every pace in the new block comes off this one time.",
            problem = if (anchorSec == null) "A time, as mm:ss." else null,
        )

        val runs = draft.runsPerWeek.trim().toIntOrNull()?.takeIf { it in 2..5 }
        fields += Field(
            key = "runsPerWeek",
            label = "Runs a week for this block",
            help = "It is allowed to change between blocks. Life does.",
            problem = if (runs == null) "Between 2 and 5." else null,
        )

        val longRun = draft.longRun.trim().ifBlank { suggestedLong.toString() }
            .toIntOrNull()?.takeIf { it in 20..180 }
        fields += Field(
            key = "longRun",
            label = "Long run now, in minutes",
            help = "Left empty, the last block's long run carries on from $suggestedLong.",
            problem = if (longRun == null) "Between 20 and 180 minutes." else null,
        )

        fields += Field(
            key = "theme",
            label = "Theme",
            help = "${themeLabel(theme)} -- the next rung of the ladder.",
        )

        if (anchorSec == null || runs == null || longRun == null) return Review(fields)

        val built = runCatching {
            PlanBuilder.addBlock(
                plan = plan,
                anchorTestSec = anchorSec,
                runsPerWeek = runs,
                theme = theme,
                longRunStartMin = longRun,
            )
        }
        return finish(fields, built, anchorSec)
    }

    private fun finish(fields: List<Field>, built: Result<Plan>, anchorSec: Int): Review {
        val plan = built.getOrElse {
            return Review(fields, problems = listOf(it.message ?: "The method cannot write that."))
        }
        return Review(
            fields = fields,
            plan = plan,
            phase = plan.trainingPhases.lastOrNull(),
            anchorSec = anchorSec,
            problems = PlanJson.validate(plan),
        )
    }

    // -------------------------------------------------------------------- output

    /** What the file will be called when it is saved. */
    fun fileName(plan: Plan): String = PlanFile.fileName(plan.id)

    /** The file's contents. The same renderer the app and the CLI read back. */
    fun render(plan: Plan): String = PlanJson.render(plan)

    /**
     * The block in words, before anything is written.
     *
     * Here rather than in any one front end because three of them show it, and a plan
     * creator whose preview disagrees with what it writes is worse than one with no preview
     * at all. Plain lines: a terminal prints them, a window puts them in a monospaced box,
     * and a web page can do the same.
     */
    fun describe(plan: Plan, phase: Phase, anchorSec: Int? = null): List<String> = buildString {
        appendLine(plan.name)
        appendLine(plan.goal.statement)
        appendLine()
        appendLine("Block   ${phase.name}")
        wrapped(phase.intent).forEach { appendLine("        $it") }
        appendLine()
        wrapped(phase.outcome.headline).forEachIndexed { i, line ->
            appendLine(if (i == 0) "Expect  $line" else "        $line")
        }
        phase.outcome.markers.forEach { appendLine("        ${it.label}: ${it.value}") }
        appendLine()
        appendLine("Weeks")
        phase.weeks.forEachIndexed { i, week ->
            val tag = when (week.kind) {
                WeekKind.RESET -> " reset"
                WeekKind.TEST -> " check-up"
                WeekKind.TAPER -> " taper"
                else -> ""
            }
            appendLine("        ${(i + 1).toString().padEnd(3)}$tag".trimEnd())
            week.slots.forEach { slot ->
                val session = plan.session(slot.session)?.title ?: slot.session
                val optional = if (slot.optional) "  (optional)" else ""
                appendLine("             $session$optional")
            }
        }
        appendLine()
        appendLine("Gate")
        phase.gate?.criteria?.forEach { appendLine("        ${it.label ?: ""}") }
        appendLine()
        // Priced from the check-up just typed, not from the plan's fallback: for a plan
        // several blocks old the fallback is the guess it started with, and a preview
        // showing paces from half a year ago is worse than showing none.
        val card = anchorSec?.let { PaceCards.forAnchor(plan, it) } ?: PaceCards.of(plan, emptyList())
        appendLine("Paces   from ${formatTime(card.anchorSec)}")
        card.zones.forEach { zone ->
            val pace = when {
                zone.untimed -> "no pace"
                else -> zone.range?.text?.plus(" /km") ?: ""
            }
            appendLine("        ${zone.label.padEnd(20)}$pace".trimEnd())
        }
    }.trimEnd().lines()

    /**
     * Prose, folded to fit beside the eight-column labels.
     *
     * The preview is monospaced because a week grid and a pace table only line up that way,
     * and a monospaced box does not wrap for you: a sentence of intent runs off the right
     * edge and is read by nobody.
     */
    private fun wrapped(text: String, width: Int = 64): List<String> {
        val out = ArrayList<String>()
        val line = StringBuilder()
        text.split(' ').forEach { word ->
            if (line.isNotEmpty() && line.length + 1 + word.length > width) {
                out.add(line.toString())
                line.clear()
            }
            if (line.isNotEmpty()) line.append(' ')
            line.append(word)
        }
        if (line.isNotEmpty()) out.add(line.toString())
        return out.ifEmpty { listOf("") }
    }

    /** Themes, in the words the method uses rather than the enum's. */
    fun themeLabel(theme: Theme): String = theme.name.lowercase().replace('_', ' ')
        .replaceFirstChar { it.uppercase() }

    /** A file name somebody will have to type: lower case, letters, digits and dashes. */
    fun slug(raw: String): String = raw.lowercase()
        .map { if (it in 'a'..'z' || it in '0'..'9') it else '-' }
        .joinToString("")
        .trim('-')
        .replace(Regex("-+"), "-")
}
