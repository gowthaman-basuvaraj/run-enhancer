package com.gowthaman.steady.cli

import com.gowthaman.steady.data.CsvFormat
import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.Repo
import com.gowthaman.steady.data.Theme
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.data.newRowId
import com.gowthaman.steady.data.nowMillis
import com.gowthaman.steady.data.parseDistanceKm
import com.gowthaman.steady.data.parseTime
import com.gowthaman.steady.data.today
import com.gowthaman.steady.logic.Ladders
import com.gowthaman.steady.logic.PaceCards
import com.gowthaman.steady.logic.PlanBuilder
import java.io.File

/**
 * `steady create` -- the paper method with the arithmetic done for you.
 *
 * Six questions, in the order `docs/plan-method.md` asks them: what are you training for,
 * what did your last check-up say, how many runs a week, and how long is the long run now.
 * Then it shows you the block it would write, the gate it would set, and the paces that fall
 * out of it, and asks once before writing anything.
 *
 * The block, not the plan. A plan written in January for May is fiction, so this writes one
 * six-week block at a time and `--add-block` is the thing you run at a gate, with the
 * check-up you have just taken in your hand.
 */
object Create {

    fun run(args: Args) {
        if (args.has("add-block")) return addBlock(args)
        newPlan(args)
    }

    // ------------------------------------------------------------------- new

    private fun newPlan(args: Args) {
        val folder = Folders.resolve(args)
        val repo = Repo(folder.store)

        println("A new plan. Six questions, and nothing is written until the end.")
        println()

        val goalDistance = askDistance(
            "1. What are you training for? A distance you can go and run.",
            args.value("goal-distance"),
            "10k",
        )
        val goalPace = askPace(
            "2. At what pace? Minutes per kilometre.",
            args.value("goal-pace"),
            suggestion = null,
            distanceM = goalDistance,
        )
        println(
            "   That is ${Ladders.label(goalDistance)} in " +
                formatTime(goalDistance * goalPace / 1000) + ".",
        )
        println()

        val anchor = askTime(
            "3. Your most recent check-up over " +
                Ladders.label(PlanBuilder.let { if (goalDistance <= 5000) goalDistance else 5000 }) +
                ", as mm:ss. If you have not run one, guess honestly; the first check-up replaces it.",
            args.value("test"),
        )
        val runs = askInt(
            "4. How many runs a week can you actually do?",
            args.value("runs"),
            default = 3,
            range = 2..5,
        )
        val longRun = askInt(
            "5. How long is your long run now, in minutes?",
            args.value("long-run"),
            default = 40,
            range = 20..180,
        )

        val id = ask("6. A short id for the file, letters and dashes.", args.value("id"))
            .lowercase().replace(Regex("[^a-z0-9-]"), "-").trim('-')
        require(id.isNotEmpty()) { "An id is needed; it becomes the file name." }
        val name = ask("   And a name for it.", args.value("name")).ifBlank {
            "${Ladders.label(goalDistance)} under ${formatTime(goalDistance * goalPace / 1000)}"
        }

        var plan = PlanBuilder.newPlan(
            id = id,
            name = name,
            goalDistanceM = goalDistance,
            goalPaceSecPerKm = goalPace,
            anchorTestSec = anchor,
            runsPerWeek = runs,
            createdOn = today().toString(),
        )
        plan = PlanBuilder.addBlock(
            plan = plan,
            anchorTestSec = anchor,
            runsPerWeek = runs,
            longRunStartMin = longRun,
        )

        println()
        describe(plan, plan.trainingPhases.last())
        println()
        if (!confirm("Write ${CsvFormat.planFile(plan.id)} into ${folder.dir}?", args)) {
            println("Nothing written.")
            return
        }
        install(repo, plan, "created")
        println("Written. Run `steady next` to see the first session.")
    }

    // ------------------------------------------------------------- add a block

    private fun addBlock(args: Args) {
        val folder = Folders.resolve(args)
        val repo = Repo(folder.store)
        val readable = repo.plans().mapNotNull { it.plan }
        val plan = args.value("plan")?.let { id -> readable.firstOrNull { it.id == id } }
            ?: com.gowthaman.steady.data.Plans.active(readable, repo.log().events)
            ?: throw UserError("No plan in this folder to add a block to.")

        val log = repo.log().forPlan(plan.id)
        val latest = log.tests
            .filter { it.testId == plan.anchor.testId && it.valid }
            .maxByOrNull { it.date }

        val anchor = args.value("test")?.let {
            parseTime(it) ?: throw UserError("I cannot read '$it' as a time.")
        } ?: latest?.durationSec
        ?: throw UserError(
            "No check-up to price the next block from.",
            "Run one and log it:  steady test ${plan.anchor.testId} <time>",
        )

        if (latest != null && args.value("test") == null) {
            println("Pricing from your check-up on ${latest.date}: ${formatTime(latest.durationSec)}.")
        }

        val theme = args.value("theme")?.let { parseTheme(it) } ?: PlanBuilder.nextTheme(plan)
        val runs = args.value("runs")?.toIntOrNull()
            ?: plan.phases.lastOrNull()?.runsPerWeek?.min
            ?: 3
        val longRun = args.value("long-run")?.toIntOrNull() ?: PlanBuilder.suggestedLongRun(plan)

        val next = PlanBuilder.addBlock(
            plan = plan,
            anchorTestSec = anchor,
            runsPerWeek = runs,
            theme = theme,
            longRunStartMin = longRun,
        )

        println()
        describe(next, next.trainingPhases.last())
        println()
        if (!confirm("Add this block to ${plan.name}?", args)) {
            println("Nothing written.")
            return
        }

        // Authoring rewrites the file, which `plan add` never does: that installs a document
        // somebody else wrote and keeps their formatting. This one is the author.
        val problems = PlanJson.validate(next)
        if (problems.isNotEmpty()) {
            throw UserError(
                "The block I built does not validate, which is a bug in me, not in you.",
                problems.first(),
            )
        }
        install(repo, next, "block added")
        println("Added. Run `steady next` to see where it starts.")
    }

    // ----------------------------------------------------------------- output

    /** What the block would be, before anything is written. */
    private fun describe(plan: Plan, phase: com.gowthaman.steady.data.Phase) {
        val card = PaceCards.of(plan, emptyList())
        println(Output.pair(plan.name, plan.goal.statement))
        println()
        println("${Output.label("Block")}${phase.name}")
        println("${Output.blank()}${phase.intent}")
        println()
        println("${Output.label("Expect")}${phase.outcome.headline}")
        phase.outcome.markers.forEach { println("${Output.blank()}${it.label}: ${it.value}") }
        println()

        println("${Output.label("Weeks")}")
        phase.weeks.forEachIndexed { i, week ->
            val tag = when (week.kind) {
                com.gowthaman.steady.data.WeekKind.RESET -> " reset"
                com.gowthaman.steady.data.WeekKind.TEST -> " check-up"
                com.gowthaman.steady.data.WeekKind.TAPER -> " taper"
                else -> ""
            }
            println("${Output.blank()}${(i + 1).toString().padEnd(3)}$tag".trimEnd())
            week.slots.forEach { slot ->
                val session = plan.session(slot.session)?.title ?: slot.session
                val optional = if (slot.optional) "  (optional)" else ""
                println("${Output.blank()}     $session$optional")
            }
        }
        println()

        println("${Output.label("Gate")}")
        phase.gate?.criteria?.forEach { println("${Output.blank()}${it.label ?: ""}") }
        println()
        Output.paceCard(card).forEach(::println)
    }

    private fun install(repo: Repo, plan: Plan, why: String) {
        repo.installPlan(plan, PlanJson.render(plan))
        repo.addEvent(
            PlanEvent(
                id = newRowId(),
                date = today(),
                planId = plan.id,
                phaseId = plan.phases.first().id,
                kind = EventKind.INSTALL,
                detail = why,
                loggedAt = nowMillis(),
            )
        )
    }

    // --------------------------------------------------------------- prompting

    /**
     * Asks, unless the answer was already on the command line.
     *
     * Both ways work, and the flag version is what makes this testable and scriptable: the
     * prompts are a convenience, not the interface.
     */
    private fun ask(question: String, given: String?): String {
        given?.let { return it.trim() }
        print("$question\n   > ")
        return readlnOrNull()?.trim().orEmpty()
    }

    private fun askInt(question: String, given: String?, default: Int, range: IntRange): Int {
        while (true) {
            val raw = ask("$question [$default]", given)
            if (raw.isBlank()) return default
            val value = raw.toIntOrNull()
            if (value != null && value in range) return value
            if (given != null) throw UserError("'$raw' is not a number between ${range.first} and ${range.last}.")
            println("   A number between ${range.first} and ${range.last}, please.")
        }
    }

    private fun askTime(question: String, given: String?): Int {
        while (true) {
            val raw = ask(question, given)
            parseTime(raw)?.let { return it }
            if (given != null) throw UserError("I cannot read '$raw' as a time.", "Use mm:ss.")
            println("   mm:ss, please. For example 42:10.")
        }
    }

    private fun askDistance(question: String, given: String?, default: String): Int {
        while (true) {
            val raw = ask("$question [$default]", given).ifBlank { default }
            val km = parseDistanceKm(raw)
            if (km != null) return (km * 1000).toInt()
            if (given != null) throw UserError("I cannot read '$raw' as a distance.")
            println("   Try 5k, 10k, 21.1k, or 1500m.")
        }
    }

    private fun askPace(question: String, given: String?, suggestion: String?, distanceM: Int): Int {
        while (true) {
            val raw = ask(question + (suggestion?.let { " [$it]" } ?: ""), given)
                .ifBlank { suggestion.orEmpty() }
            val pace = parseTime(raw)
            if (pace != null && pace in 150..900) return pace
            if (given != null) throw UserError("I cannot read '$raw' as a pace.", "Use mm:ss per kilometre.")
            println("   mm:ss per kilometre. For example 6:00, which is ${Ladders.label(distanceM)} in " +
                formatTime(distanceM * 360 / 1000) + ".")
        }
    }

    private fun confirm(question: String, args: Args): Boolean {
        if (args.has("yes") || args.has("force")) return true
        print("$question [y/N] ")
        return readlnOrNull()?.trim()?.lowercase()?.startsWith("y") == true
    }

    private fun parseTheme(raw: String): Theme {
        val key = raw.trim().lowercase().replace('_', '-')
        return Theme.entries.firstOrNull {
            it.name.lowercase().replace('_', '-') == key
        } ?: throw UserError(
            "'$raw' is not a theme.",
            "One of: " + PlanBuilder.THEME_ORDER.joinToString(", ") {
                it.name.lowercase().replace('_', '-')
            },
        )
    }
}
