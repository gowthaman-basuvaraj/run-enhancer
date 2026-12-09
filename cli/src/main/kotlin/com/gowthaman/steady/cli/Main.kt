package com.gowthaman.steady.cli

import com.gowthaman.steady.data.CsvFormat
import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Parsed
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanJson
import com.gowthaman.steady.data.Plans
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.Repo
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Units
import com.gowthaman.steady.data.YearMonth
import com.gowthaman.steady.data.agoLabel
import com.gowthaman.steady.data.fmt
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.data.newRowId
import com.gowthaman.steady.data.nowMillis
import com.gowthaman.steady.data.parseDistanceKm
import com.gowthaman.steady.data.parseTime
import com.gowthaman.steady.data.today
import com.gowthaman.steady.logic.GateVerdict
import com.gowthaman.steady.logic.Gates
import com.gowthaman.steady.logic.PaceCards
import com.gowthaman.steady.logic.PhaseProgress
import com.gowthaman.steady.logic.PlanState
import com.gowthaman.steady.logic.Advisor
import com.gowthaman.steady.logic.Dashboards
import com.gowthaman.steady.logic.Share
import com.gowthaman.steady.logic.Demo
import com.gowthaman.steady.logic.PlanStates
import com.gowthaman.steady.logic.Position
import com.gowthaman.steady.logic.SlotProgress
import com.gowthaman.steady.logic.SlotRef
import com.gowthaman.steady.logic.Stats
import java.io.File
import java.io.FileDescriptor
import java.io.FileOutputStream
import java.io.PrintStream
import kotlin.system.exitProcess
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.minus

fun main(rawArgs: Array<String>) {
    // Console code pages vary, and a plan's text has en dashes in it.
    System.setOut(PrintStream(FileOutputStream(FileDescriptor.out), true, "UTF-8"))
    System.setErr(PrintStream(FileOutputStream(FileDescriptor.err), true, "UTF-8"))
    try {
        run(rawArgs.toList())
    } catch (e: UserError) {
        System.err.println("steady: ${e.message}")
        e.hint?.let { System.err.println("  $it") }
        exitProcess(1)
    }
}

private fun run(raw: List<String>) {
    if (raw.isEmpty()) return help(null)

    val args = Args(raw)
    val first = args.positional.firstOrNull()

    if (args.has("help") || first == "help") {
        if (first == "help") args.takeCommand()
        return help(args.positional.firstOrNull())
    }
    if (args.has("version") || first == "version") {
        return println("steady 0.1, plan schema v${PlanJson.SUPPORTED_VERSION}")
    }

    when (first) {
        "init" -> { args.takeCommand(); return init(args) }
        "validate" -> { args.takeCommand(); return validate(args) }
        "plan" -> { args.takeCommand(); return plan(args) }
        "next" -> { args.takeCommand(); return next(args) }
        "today" -> { args.takeCommand(); return todayCommand(args) }
        "share" -> { args.takeCommand(); return share(args) }
        "paces" -> { args.takeCommand(); return paces(args) }
        "log" -> { args.takeCommand(); return log(args) }
        "test" -> { args.takeCommand(); return test(args) }
        "skip" -> { args.takeCommand(); return skip(args) }
        "gate" -> { args.takeCommand(); return gate(args) }
        "status" -> { args.takeCommand(); return status(args) }
        "summary" -> { args.takeCommand(); return summary(args) }
        "dashboard" -> { args.takeCommand(); return dashboard(args) }
        "demo" -> { args.takeCommand(); return demo(args) }
        "create" -> { args.takeCommand(); return Create.run(args) }
        "undo" -> { args.takeCommand(); return undo(args) }
    }
    throw UserError("'$first' is not a command.", "Try: steady help")
}

// --------------------------------------------------------------------- loading

/** Everything a command that reads the folder needs, loaded once. */
private class Active(
    val folder: Folder,
    val repo: Repo,
    val plan: Plan,
    val log: Log,
    val state: PlanState,
)

private fun load(args: Args): Active {
    val folder = Folders.resolve(args)
    val repo = Repo(folder.store)
    val plan = activePlan(repo, args)
    val log = repo.log()
    return Active(folder, repo, plan, log, PlanStates.of(plan, log))
}

/**
 * Which plan the folder is running.
 *
 * One plan is the normal case and needs no ceremony. With several, the most recently
 * installed one that has not been retired wins, because a new target is a new plan file and
 * the old one stays in the folder as history.
 */
private fun activePlan(repo: Repo, args: Args): Plan {
    val installed = repo.plans()
    val usable = installed.mapNotNull { it.plan }

    if (usable.isEmpty()) {
        if (installed.isEmpty()) {
            throw UserError(
                "There is no plan in this folder.",
                "Add one:  steady plan add plans/sub6-10k.steadyplan",
            )
        }
        throw UserError(
            "The plan file in this folder cannot be read.",
            "See why:  steady validate ${installed.first().fileName}",
        )
    }

    args.value("plan")?.let { id ->
        return usable.firstOrNull { it.id == id }
            ?: throw UserError(
                "No plan with the id '$id' in this folder.",
                "Installed: " + usable.joinToString(", ") { it.id },
            )
    }

    if (usable.size == 1) return usable.single()

    val events = repo.log().events
    val retired = events.filter { it.kind == EventKind.RETIRE }.map { it.planId }.toSet()
    val live = usable.filter { it.id !in retired }.ifEmpty { usable }
    val installedAt = events.filter { it.kind == EventKind.INSTALL }
        .associate { it.planId to it.loggedAt }
    return live.maxByOrNull { installedAt[it.id] ?: 0L } ?: live.first()
}

private fun readPlanFile(path: String): Pair<Plan, List<String>> {
    val file = File(path)
    if (!file.isFile) throw UserError("$path is not a file.")
    return when (val parsed = PlanJson.parse(file.readText())) {
        is Parsed.Ok -> parsed.value to parsed.warnings
        is Parsed.Failed -> {
            System.err.println("steady: $path is not a usable plan.")
            parsed.problems.forEach { System.err.println("  - $it") }
            exitProcess(1)
        }
    }
}

// -------------------------------------------------------------------- commands

private fun init(args: Args) {
    val path = args.next("the folder to use", "steady init /path/to/your/synced/folder")
    val dir = File(path)
    if (!dir.isDirectory) throw UserError("$path is not a directory.")
    val canonical = dir.canonicalFile
    Folders.configFile().writeText(canonical.path)
    println("Steady will use $canonical")

    val repo = Repo(DirectoryStore(canonical))
    val plans = repo.plans().mapNotNull { it.plan }
    when {
        plans.isEmpty() -> println("No plan here yet.  steady plan add <file.json>")
        else -> println("Plan: " + plans.joinToString(", ") { "${it.id} (${it.name})" })
    }
}

private fun validate(args: Args) {
    val path = args.next("a plan file to check", "steady validate plans/sub6-10k.steadyplan")
    val (plan, warnings) = readPlanFile(path)
    println("${plan.name} (${plan.id}) reads cleanly.")
    println(
        "  ${plan.phases.size} phases, ${plan.phases.sumOf { it.weeks.size }} weeks, " +
            "${plan.sessions.size} sessions, ${plan.tests.size} tests"
    )
    println("  Goal: ${plan.goal.statement}")
    warnings.forEach { println("  note: $it") }
}

private fun plan(args: Args) {
    when (val sub = args.takeCommand()) {
        "add" -> {
            val path = args.next("a plan file to add", "steady plan add plans/sub6-10k.steadyplan")
            val (plan, warnings) = readPlanFile(path)
            val folder = Folders.resolve(args)
            val repo = Repo(folder.store)
            repo.installPlan(plan, File(path).readText())
            repo.addEvent(
                PlanEvent(
                    id = newRowId(),
                    date = today(),
                    planId = plan.id,
                    phaseId = plan.phases.first().id,
                    kind = EventKind.INSTALL,
                    detail = File(path).name,
                    loggedAt = nowMillis(),
                )
            )
            println("Added ${plan.name} to ${folder.dir} as ${CsvFormat.planFile(plan.id)}")
            warnings.forEach { println("  note: $it") }
            println()
            next(args)
        }
        "ls", null -> {
            val folder = Folders.resolve(args)
            val repo = Repo(folder.store)
            val installed = repo.plans()
            if (installed.isEmpty()) {
                println("No plans in ${folder.dir}.")
                return
            }
            val events = repo.log().events
            val readable = installed.mapNotNull { it.plan }
            val archived = Plans.archivedIds(events)
            val current = Plans.active(readable, events)

            installed.forEach { entry ->
                val found = entry.plan
                if (found == null) {
                    println("${entry.fileName}  unreadable")
                    entry.problems.take(3).forEach { println("    - $it") }
                } else {
                    val mark = when {
                        found.id == current?.id -> "running"
                        found.id in archived -> "archived"
                        else -> "idle"
                    }
                    println(
                        Output.pair(
                            mark.padEnd(9) + found.id + "  " + found.name,
                            found.goal.statement,
                        )
                    )
                }
            }
        }
        "show" -> {
            val active = load(args)
            showPlan(active)
        }
        "use" -> {
            val (repo, plan) = namedPlan(args, "use")
            repo.activatePlan(plan, dateFrom(args))
            println("Now running ${plan.name}.")
            println()
            next(args)
        }
        "archive" -> {
            val (repo, plan) = namedPlan(args, "archive")
            repo.archivePlan(plan, dateFrom(args), args.value("why") ?: "")
            println("Archived ${plan.name}.")
            println("  The file, the runs and the check-ups all stay. It stops being the plan you are running, nothing more.")
            println("  Bring it back with:  steady plan use ${plan.id}")
        }
        "delete" -> {
            val (repo, plan) = namedPlan(args, "delete")
            val log = repo.log().forPlan(plan.id)
            val rows = log.links.size + log.tests.size + log.events.size
            if (!args.has("force")) {
                println("This would delete ${plan.name} and the $rows rows Steady recorded about it:")
                println("  ${log.links.size} session links, ${log.tests.size} check-up results, ${log.events.size} decisions.")
                println("  Your runs stay in the folder. The plan does not come back.")
                println()
                println("Archiving keeps all of it, and is almost certainly what you want:")
                println("  steady plan archive ${plan.id}")
                println()
                println("To go ahead:  steady plan delete ${plan.id} --force")
                return
            }
            val removed = repo.deletePlan(plan.id)
            println("Deleted ${plan.name} and $removed rows. Your runs are untouched.")
        }
        else -> throw UserError(
            "'plan " + sub + "' is not a command.",
            "Try: steady plan ls | show | add | use | archive | delete",
        )
    }
}

private fun showPlan(active: Active) {
    val plan = active.plan
    println(Output.pair(plan.name, plan.id))
    plan.subtitle?.let { println("  $it") }
    println("  ${plan.goal.statement}")
    println()
    active.state.phases.forEachIndexed { i, progress ->
        val state = when {
            progress.phase.id == active.state.currentPhase?.phase?.id -> "current"
            progress.finished -> "done"
            progress.started -> "started"
            else -> "ahead"
        }
        val weeks = "${progress.weeksDone}/${progress.weeks.size} weeks"
        val extended = if (progress.extensionsUsed > 0) ", +${progress.extensionsUsed * 3}w" else ""
        println(
            Output.pair(
                "${i + 1}. ${progress.phase.name}",
                "$state, $weeks$extended, ${progress.runs} runs",
            )
        )
        println("     ${progress.phase.outcome.headline}")
    }
    println()
    plan.notes.forEach { println("  - $it") }
}

/**
 * Two lines: what today is for, and where that is in the plan.
 *
 * Separate from `next` because it answers a different question. `next` is "what is the next
 * unfinished session", which is a fact about the plan; this is "is today a running day",
 * which is a fact about today and the one worth putting in a notification or a shell prompt.
 */
/**
 * Progress as text, on stdout.
 *
 * There is no share sheet on a laptop, so this prints and lets the shell do the rest:
 * `steady share | pbcopy`, or into an email, or into your own notes. The same text the phone
 * hands to the share sheet, from the same builder.
 */
private fun share(args: Args) {
    val active = load(args)

    val wantsRun = args.has("last") || args.value("run") != null
    if (!wantsRun) {
        println(Share.progress(Dashboards.of(active.plan, active.log, active.state, today())))
        return
    }

    val runs = active.log.runs
    val entry = args.value("run")?.let { id ->
        runs.firstOrNull { it.id == id }
            ?: throw UserError("No run with the id '$id' in this folder.")
    } ?: runs.maxWithOrNull(compareBy({ it.date }, { it.loggedAt }))
        ?: throw UserError("No runs logged yet.")

    val link = active.log.links
        .filter { it.planId == active.plan.id && it.runId == entry.id }
        .maxByOrNull { it.loggedAt }

    println(Share.activity(active.plan, entry, link, active.state))
}

private fun todayCommand(args: Args) {
    val active = load(args)
    val advice = Advisor.advise(active.state, active.log, today())

    println(advice.headline)
    println("  " + advice.detail)
    advice.where?.let { println("  " + it) }

    if (advice.kind == Advisor.Kind.REST) {
        advice.readyOn?.let { println("  due from " + it) }
    }
    if (advice.kind == Advisor.Kind.RUN && !args.has("quiet")) {
        advice.session?.let { session ->
            println()
            Output.session(session, active.state.card, indent = "  ").forEach(::println)
        }
    }
}

private fun next(args: Args) {
    val active = load(args)
    val state = active.state

    when (val position = state.position) {
        is Position.Finished -> {
            println("Plan finished: ${active.plan.goal.statement}")
            println("A new target is a new plan file.  steady plan add <file.json>")
            return
        }
        is Position.AwaitingDecision -> {
            val progress = state.phase(position.phase.id)!!
            Output.heading(active.plan, progress, null).forEach(::println)
            println()
            Output.gate(position.verdict).forEach(::println)
            println()
            println(decisionAdvice(position.verdict, progress))
            return
        }
        is Position.InWeek -> {
            val progress = state.currentPhase!!
            Output.heading(active.plan, progress, position.week).forEach(::println)
            position.week.week.label?.let { println("  $it") }
            println()

            // The rest-day answer first, because it is the one that changes what you do with
            // the next hour. The session below it is still what comes next either way.
            val advice = Advisor.advise(state, active.log, today())
            if (advice.kind == Advisor.Kind.REST) {
                println(Output.label("Today") + advice.headline + " - " + advice.detail)
                advice.readyOn?.let { println(Output.blank() + "due from " + it) }
                println()
            }

            val remaining = position.week.remaining
            if (remaining.isEmpty()) {
                println("Week complete. Run `steady next` again once a run is logged.")
                return
            }

            val up = remaining.first()
            println("${Output.label("Up next")}${Output.slotLine(up)}")
            up.slot.note?.let { println("${Output.blank()}$it") }
            Output.session(up.session, state.card, indent = Output.blank()).forEach(::println)

            remaining.drop(1).forEachIndexed { i, slot ->
                println()
                println("${Output.label(if (i == 0) "Then" else "")}${Output.slotLine(slot)}")
            }

            if (args.has("week")) {
                println()
                println("${Output.label("This week")}")
                Output.week(position.week).forEach(::println)
            }

            println()
            Output.gate(state.currentGate).forEach(::println)
        }
    }
}

private fun paces(args: Args) {
    val active = load(args)
    if (args.has("why")) {
        Output.words(active.state.card).forEach(::println)
        return
    }
    Output.paceCard(active.state.card).forEach(::println)

    val tests = active.log.forPlan(active.plan.id).tests
    val previous = PaceCards.before(active.plan, tests)
    println()
    when {
        active.state.card.fromFallback ->
            println("No check-up yet, so these are the plan's guess. The first one makes them real.")
        // Comparing against the fallback would read as "two seconds slower than before",
        // which is a comparison with a number nobody ran.
        previous == null || previous.fromFallback ->
            println("Your first check-up, so there is nothing to compare it with yet.")
        previous.testPaceSec == active.state.card.testPaceSec ->
            println("The same pace as the check-up before it.")
        else -> {
            val moved = previous.testPaceSec - active.state.card.testPaceSec
            val direction = if (moved > 0) "faster" else "slower"
            println(
                "Every pace above is ${formatTime(kotlin.math.abs(moved))}/km $direction " +
                    "than it was before the last check-up."
            )
        }
    }
}

private fun log(args: Args) {
    val active = load(args)
    val date = dateFrom(args)

    val distanceKm = parseDistanceKm(args.next("the distance", "steady log 7.2km 52:30"))
        ?: throw UserError("I cannot read that distance.", "Try: 7.2km, 7200m, or 4.5mi")
    val rawTime = args.next("the time", "steady log 7.2km 52:30")
    val durationSec = parseTime(rawTime)
        ?: throw UserError("I cannot read '$rawTime' as a time.", "Try: 52:30, or 1:12:40")

    val status = when {
        args.has("partial") -> LinkStatus.PARTIAL
        else -> LinkStatus.DONE
    }
    val felt = args.value("felt")?.toIntOrNull()?.coerceIn(1, 5) ?: 0
    val notes = args.value("notes") ?: ""

    val run = RunEntry(
        id = newRowId(),
        date = date,
        activity = Units.RUN,
        durationSec = durationSec,
        distance = distanceKm,
        distUnit = Units.KM,
        notes = notes,
        loggedAt = nowMillis(),
    )
    active.repo.addRun(run)
    val written = arrayListOf(LastWrite.Row(CsvFormat.CARDIO_PREFIX, run.id, date.toString()))

    val slot = if (args.has("extra")) null else chooseSlot(active, args)
    if (slot != null) {
        val link = SlotLink(
            id = newRowId(),
            date = date,
            runId = run.id,
            planId = active.plan.id,
            phaseId = slot.phaseId,
            weekId = slot.weekId,
            sessionId = slot.sessionId,
            status = status,
            felt = felt,
            notes = notes,
            loggedAt = nowMillis(),
        )
        active.repo.addLink(link)
        written.add(LastWrite.Row(CsvFormat.SLOT_PREFIX, link.id, date.toString()))
    }
    LastWrite.remember(written)

    val pace = run.paceSecPerKm?.let { "${formatTime(it)}/km" } ?: "no pace"
    println("Logged ${distanceKm.fmt(2)} km in ${formatTime(durationSec)}, $pace, on $date")
    if (slot == null) {
        println("  As an extra run. It counts towards the month and advances nothing.")
        active.state.pendingTest()?.let { (def, _) ->
            println("  This week is waiting for the ${def.name}:  steady test ${def.id} <time>")
        }
    } else {
        val title = active.plan.session(slot.sessionId)?.title ?: slot.sessionId
        println("  Against: $title" + if (status == LinkStatus.PARTIAL) " (cut short)" else "")
    }
    println()
    next(Args(listOfNotNull("next", args.value("dir")?.let { "--dir=$it" })))
}

/**
 * Which slot a logged run satisfies.
 *
 * `--slot <week>/<session>` when it matters, and otherwise whatever the current week wants
 * next. The rule for "next" lives in :core -- it is the same rule the app uses, and it is
 * the one that knows never to consume a check-up slot.
 */
private fun chooseSlot(active: Active, args: Args): SlotRef? {
    args.value("slot")?.let { raw ->
        val parts = raw.split('/')
        if (parts.size != 2) {
            throw UserError("--slot wants <week>/<session>.", "For example: --slot p2w3/s2x12")
        }
        val (weekId, sessionId) = parts
        val phase = active.plan.phases.firstOrNull { p ->
            p.weeks.any { it.id == weekId && it.slots.any { s -> s.session == sessionId } }
        } ?: throw UserError("No week '$weekId' with a session '$sessionId' in this plan.")
        return SlotRef(phase.id, weekId, sessionId)
    }
    return active.state.nextTarget()
}

private fun test(args: Args) {
    val active = load(args)
    val date = dateFrom(args)

    val testId = args.next("which test", "steady test t5k 36:52")
    val def = active.plan.test(testId)
        ?: throw UserError(
            "No test '$testId' in this plan.",
            "This plan has: " + active.plan.tests.joinToString(", ") { it.id },
        )
    val rawTime = args.next("the time", "steady test $testId 36:52")
    val durationSec = parseTime(rawTime)
        ?: throw UserError("I cannot read '$rawTime' as a time.", "Try: 36:52, or 1:02:30")

    val valid = !args.has("invalid")
    val notes = args.value("notes") ?: ""

    // A check-up is also a run, and leaving it out of the cardio file would make the month's
    // run count wrong. One row each, linked by id.
    val run = RunEntry(
        id = newRowId(),
        date = date,
        activity = Units.RUN,
        durationSec = durationSec,
        distance = def.distanceM / 1000.0,
        distUnit = Units.KM,
        notes = listOf(def.name, notes).filter { it.isNotBlank() }.joinToString(" - "),
        loggedAt = nowMillis(),
    )
    active.repo.addRun(run)
    val written = arrayListOf(LastWrite.Row(CsvFormat.CARDIO_PREFIX, run.id, date.toString()))

    val result = TestResult(
        id = newRowId(),
        date = date,
        planId = active.plan.id,
        testId = testId,
        distanceM = def.distanceM,
        durationSec = durationSec,
        valid = valid,
        notes = notes,
        loggedAt = nowMillis(),
    )
    active.repo.addTest(result)
    written.add(LastWrite.Row(CsvFormat.TEST_PREFIX, result.id, date.toString()))

    // If the current week is waiting for the session this test is taken inside, that session
    // is now done.
    val week = active.state.currentWeek
    val pending = week?.remaining?.firstOrNull { it.session.id == def.sessionId }
    if (pending != null) {
        val link = SlotLink(
            id = newRowId(),
            date = date,
            runId = run.id,
            planId = active.plan.id,
            phaseId = week.occurrence.phase.id,
            weekId = week.week.id,
            sessionId = def.sessionId,
            status = LinkStatus.DONE,
            felt = args.value("felt")?.toIntOrNull()?.coerceIn(1, 5) ?: 0,
            notes = notes,
            loggedAt = nowMillis(),
        )
        active.repo.addLink(link)
        written.add(LastWrite.Row(CsvFormat.SLOT_PREFIX, link.id, date.toString()))
    }
    LastWrite.remember(written)

    val pace = formatTime(result.paceSecPerKm)
    println("${def.name}: ${formatTime(durationSec)} ($pace/km) on $date")
    if (!valid) {
        println("  Marked invalid, so it stays in the history and out of the pace card.")
    }

    if (valid && def.anchors) {
        println()
        val after = load(args)
        Output.paceCard(after.state.card).forEach(::println)
    }

    println()
    val after = load(args)
    val progress = after.state.currentPhase ?: after.state.phase(active.plan.phases.last().id)
    if (progress != null) {
        val verdict = after.state.verdict(progress)
        Output.gate(verdict).forEach(::println)
        if (verdict !is GateVerdict.NotReady && verdict !is GateVerdict.NoGate) {
            println()
            println(decisionAdvice(verdict, progress))
        }
    }
}

private fun skip(args: Args) {
    val active = load(args)
    val week = active.state.currentWeek
        ?: throw UserError("Nothing to skip: the plan is not mid-week.")
    val wanted = args.positional.firstOrNull()
    val slot = if (wanted != null) {
        week.slots.firstOrNull { it.session.id == wanted && !it.satisfied }
            ?: throw UserError(
                "'$wanted' is not an unfinished session in this week.",
                "This week: " + week.remaining.joinToString(", ") { it.session.id },
            )
    } else {
        week.remaining.firstOrNull() ?: throw UserError("Nothing left in this week to skip.")
    }

    val date = dateFrom(args)
    val link = SlotLink(
        id = newRowId(),
        date = date,
        runId = "",
        planId = active.plan.id,
        phaseId = week.occurrence.phase.id,
        weekId = week.week.id,
        sessionId = slot.session.id,
        status = LinkStatus.SKIPPED,
        notes = args.value("why") ?: args.value("notes") ?: "",
        loggedAt = nowMillis(),
    )
    active.repo.addLink(link)
    LastWrite.remember(listOf(LastWrite.Row(CsvFormat.SLOT_PREFIX, link.id, date.toString())))
    println("Skipped: ${slot.session.title}")
    println("  Not a run, so it does not count towards the phase's volume.")
}

private fun gate(args: Args) {
    val active = load(args)
    val progress = active.state.currentPhase
        ?: throw UserError("The plan is finished; there is no gate left to judge.")
    val verdict = active.state.verdict(progress)

    Output.heading(active.plan, progress, active.state.currentWeek).forEach(::println)
    println()
    Output.gate(verdict).forEach(::println)
    println()

    val decide = args.value("decide")
    if (decide == null) {
        println(decisionAdvice(verdict, progress))
        if (verdict !is GateVerdict.NotReady) {
            println()
            println("Record it with:  steady gate --decide advance    or    --decide extend")
        }
        return
    }

    val kind = when (decide.lowercase()) {
        "advance" -> EventKind.ADVANCE
        "extend" -> EventKind.EXTEND
        else -> throw UserError("--decide takes 'advance' or 'extend'.")
    }

    if (!progress.complete && kind == EventKind.ADVANCE) {
        println("Note: this phase still has unfinished weeks. Advancing anyway.")
    }
    if (kind == EventKind.EXTEND && Gates.extensionsExhausted(progress.phase, progress.extensionsUsed)) {
        throw UserError(
            "This phase has used all ${progress.extensionsUsed} of its extensions.",
            Gates.adviceOnMiss(progress.phase, progress.extensionsUsed),
        )
    }

    val event = PlanEvent(
        id = newRowId(),
        date = dateFrom(args),
        planId = active.plan.id,
        phaseId = progress.phase.id,
        kind = kind,
        detail = Output.verdictLine(verdict),
        loggedAt = nowMillis(),
    )
    active.repo.addEvent(event)
    LastWrite.remember(listOf(LastWrite.Row(CsvFormat.EVENT_PREFIX, event.id, event.date.toString())))
    println(if (kind == EventKind.ADVANCE) "Advanced past ${progress.phase.name}." else "Extended ${progress.phase.name}.")
    println()
    next(args)
}

private fun decisionAdvice(verdict: GateVerdict, progress: PhaseProgress): String = when (verdict) {
    is GateVerdict.NoGate, is GateVerdict.Pass ->
        "Advance to the next phase:  steady gate --decide advance"
    is GateVerdict.PassWithinTolerance ->
        "Inside the tolerance, so this counts as a pass:  steady gate --decide advance"
    is GateVerdict.Miss ->
        Gates.adviceOnMiss(progress.phase, progress.extensionsUsed) +
            "\n  steady gate --decide extend"
    is GateVerdict.NotReady ->
        "Nothing to decide yet: " + verdict.missing.joinToString("; ")
}

private fun status(args: Args) {
    val active = load(args)
    val state = active.state
    val runs = active.log.runs
    val month = YearMonth.from(today())
    val thisMonth = Stats.countIn(runs, month)

    println(Output.pair(active.plan.name, active.plan.goal.statement))

    when (val position = state.position) {
        is Position.Finished -> println("${Output.label("Position")}finished")
        is Position.AwaitingDecision ->
            println(
                "${Output.label("Position")}${Output.phaseLabel(active.plan, position.phase)}, " +
                    "waiting on a gate decision"
            )
        is Position.InWeek -> {
            val progress = state.currentPhase!!
            println(
                "${Output.label("Position")}${Output.phaseLabel(active.plan, progress.phase)}, " +
                    "week ${position.week.occurrence.number} of ${progress.phase.weeks.size}"
            )
            position.week.remaining.firstOrNull()?.let {
                println("${Output.label("Up next")}${it.session.title}")
            }
        }
    }

    println("${Output.label("Paces")}easy ${state.card.paceText("easy") ?: "-"}, steady ${state.card.paceText("steady") ?: "-"}, goal ${state.card.paceText("goal") ?: "-"}")
    println("${Output.label("Runs")}$thisMonth this month ($month), ${runs.size} in the folder")
    Stats.daysSinceLastRun(runs, today())?.let {
        println("${Output.label("Last run")}${agoLabel(it)}")
    }
    if (state.extras.isNotEmpty()) {
        val n = state.extras.size
        println("${Output.label("Extras")}$n run${if (n == 1) "" else "s"} not attached to a session")
    }
    state.currentPhase?.let { progress ->
        println()
        Output.gate(state.verdict(progress)).forEach(::println)
    }
}

private fun summary(args: Args) {
    val active = load(args)
    val runs = active.log.runs
    val months = if (args.has("all")) 24 else 6

    // Ending the window today is the honest default, but a window with nothing in it tells
    // somebody coming back after a break only that they have been away. End it at the last
    // run instead, and say so.
    val lastRun = runs.maxByOrNull { it.date }?.date
    val recent = lastRun != null && Stats.totals(runs, lastRun, today()).runs > 0 &&
        Stats.byMonth(runs, months, today()).any { it.runs > 0 }
    val upTo = if (recent || lastRun == null) today() else lastRun

    println(Output.pair(active.plan.name, "$months months to $upTo"))
    if (upTo != today()) {
        println("  Nothing logged recently, so this ends at your last run.")
    }
    println()
    println("${Output.label("Month")}runs   km     minutes")
    Stats.byMonth(runs, months, upTo).forEach { m ->
        println(
            "${Output.label(m.month.toString())}${m.runs.toString().padStart(4)}  " +
                "${m.km.fmt(1).padStart(6)}  ${m.minutes.toString().padStart(7)}"
        )
    }

    val tests = active.log.forPlan(active.plan.id).tests
    active.plan.tests.forEach { def ->
        val history = Stats.history(tests, def.id)
        if (history.isEmpty()) return@forEach
        println()
        println("${def.name}")
        history.forEach { point ->
            val delta = point.deltaSec?.let {
                if (it >= 0) "  ${formatTime(it)} faster" else "  ${formatTime(-it)} slower"
            } ?: ""
            val invalid = if (!point.result.valid) "  (invalid)" else ""
            println(
                "  ${point.result.date}  ${formatTime(point.result.durationSec).padStart(8)}  " +
                    "${formatTime(point.result.paceSecPerKm)}/km$delta$invalid"
            )
        }
    }

    val trend = Stats.easyPaceTrend(active.plan, active.log, months, upTo)
    if (trend.isNotEmpty()) {
        println()
        println("Easy pace, by month - the same breathing covering more ground")
        trend.forEach { point ->
            println("  ${point.month}  ${formatTime(point.secPerKm).padStart(8)}/km  from ${point.runs} runs")
        }
    }
}

private fun undo(args: Args) {
    val folder = Folders.resolve(args)
    val repo = Repo(folder.store)
    val rows = LastWrite.recall()
    if (rows.isEmpty()) throw UserError("Nothing to undo on this machine.")

    rows.forEach { row ->
        val date = CsvFormat.parseDate(row.date) ?: return@forEach
        if (row.prefix == CsvFormat.CARDIO_PREFIX) {
            val entry = repo.log().runs.firstOrNull { it.id == row.id }
            if (entry != null) repo.removeRun(entry)
        } else {
            repo.remove(row.id, date, row.prefix)
        }
    }
    LastWrite.forget()
    println("Undone: ${rows.size} row${if (rows.size == 1) "" else "s"}.")
}

/** Resolves `steady plan <verb> <id>`, defaulting to the plan the folder is running. */
private fun namedPlan(args: Args, verb: String): Pair<Repo, Plan> {
    val folder = Folders.resolve(args)
    val repo = Repo(folder.store)
    val readable = repo.plans().mapNotNull { it.plan }
    if (readable.isEmpty()) throw UserError("There are no readable plans in this folder.")

    val wanted = args.positional.firstOrNull()
    val plan = when {
        wanted != null -> readable.firstOrNull { it.id == wanted }
            ?: throw UserError(
                "No plan with the id " + wanted + " here.",
                "In this folder: " + readable.joinToString(", ") { it.id },
            )
        readable.size == 1 -> readable.single()
        else -> Plans.active(readable, repo.log().events)
            ?: throw UserError(
                "Which plan?",
                "steady plan " + verb + " <id>  -  " + readable.joinToString(", ") { it.id },
            )
    }
    return repo to plan
}

private fun dashboard(args: Args) {
    val active = load(args)
    val board = Dashboards.of(active.plan, active.log, active.state, today())

    println(Output.pair(active.plan.name, active.plan.goal.statement))
    println()
    Output.dashboard(board, active.plan).forEach(::println)
}

/**
 * Fills the folder with an invented history, for looking at the dashboard before there is
 * six months of a real one -- and for testing a plan you have just written.
 *
 * It drives the real engine day by day, so it is also the hardest test the fold gets: a plan
 * whose gates cannot be met makes this run out of weeks, which is worth knowing before
 * spending six months finding out.
 */
private fun demo(args: Args) {
    val folder = Folders.resolve(args)
    val repo = Repo(folder.store)
    val readable = repo.plans().mapNotNull { it.plan }
    val plan = args.value("plan")?.let { id -> readable.firstOrNull { it.id == id } }
        ?: Plans.active(readable, repo.log().events)
        ?: throw UserError("No plan in this folder to invent a history for.")

    val existing = repo.log().forPlan(plan.id)
    if (existing.links.isNotEmpty() && !args.has("force")) {
        throw UserError(
            "${plan.name} already has ${existing.links.size} sessions logged against it.",
            "Invented history on top of a real one would be indistinguishable from it. " +
                "Use a different folder, or --force if this folder is already a test one.",
        )
    }

    val weeks = args.value("weeks")?.toIntOrNull() ?: 26
    val effort = Demo.Effort.from(args.value("effort"))
    val seed = args.value("seed")?.toIntOrNull() ?: 1
    val from = args.value("from")?.let {
        CsvFormat.parseDate(it) ?: throw UserError("I cannot read " + it + " as a date.")
    } ?: today().minus(weeks * 7, DateTimeUnit.DAY)

    // Generated forward from `from`, then slid so it ends two days ago: how long a plan
    // takes depends on its gates, so the end date cannot be known before running it.
    //
    // --ending pins that last day. Without it the history is tied to whatever today is,
    // which is right for somebody trying the app and wrong for anything that has to produce
    // the same bytes twice -- the reference screenshots being the reason it exists.
    val ending = args.value("ending")?.let {
        CsvFormat.parseDate(it) ?: throw UserError("I cannot read " + it + " as a date.")
    } ?: today().minus(2, DateTimeUnit.DAY)
    val generated = Demo.history(plan, from, weeks, effort, seed)
    val result = with(Demo) { generated.endingOn(ending) }
    val log = result.log

    log.runs.forEach(repo::addRun)
    log.links.forEach(repo::addLink)
    log.tests.forEach(repo::addTest)
    log.events.forEach(repo::addEvent)

    println("Invented ${result.days} days of a ${effort.label} history for ${plan.name}, from $from.")
    println(
        "  ${log.runs.size} runs, ${log.links.count { it.status == LinkStatus.SKIPPED }} skipped slots, " +
            "${log.tests.size} check-ups, ${log.events.size} decisions."
    )
    result.stoppedEarly?.let { println("  Stopped early: $it") }
    println()
    status(args)
}

// --------------------------------------------------------------------- helpers

private fun dateFrom(args: Args): LocalDate {
    val raw = args.value("date") ?: return today()
    return when (raw.lowercase()) {
        "today" -> today()
        "yesterday" -> today().minus(1, DateTimeUnit.DAY)
        else -> CsvFormat.parseDate(raw)
            ?: throw UserError("I cannot read '$raw' as a date.", "Use YYYY-MM-DD, or 'yesterday'.")
    }
}

private fun help(topic: String?) {
    if (topic != null && topic in TOPICS) {
        println(TOPICS[topic])
        return
    }
    println(
        """
        steady - run a training plan from the folder it lives in

          steady today                     is today a running day, and which one
          steady next                      what to do next, with the paces worked out
          steady paces [--why]             the pace card; --why, what each effort is for
          steady status                    where you are, in four lines
          steady log <dist> <time>         log a run against the next session
          steady test <test> <time>        log a check-up; re-prices every pace in the plan
          steady gate                      judge the phase, and record the decision
          steady skip [session]            pass over a session without running it
          steady dashboard                 the whole picture: progress, months, trends
          steady share [--last]            progress, or your last run, as plain text
          steady summary                   runs by month, test history, easy-pace trend
          steady undo                      remove what the last command wrote

          steady init <folder>             remember which folder holds the data
          steady plan add <file.json>      validate a plan and install it
          steady plan ls | plan show       what is installed, and how far through it you are
          steady plan use <id>             make an installed plan the one you are running
          steady plan archive <id>         put a plan aside, keeping all of its history
          steady plan delete <id>          remove a plan and its records; keeps the runs
          steady validate <file.json>      check a plan file without installing it
          steady create                    write a new plan, one block at a time
          steady create --add-block        write the next block, from your last check-up
          steady demo [--weeks 26]         invent a history, for trying the dashboard out

        Options
          --dir <folder>                   use this folder instead of the remembered one
          --date <YYYY-MM-DD|yesterday>    log against another day
          --felt <1-5>                     how it went
          --partial                        the session was cut short
          --extra                           a run that is not part of the plan
          --slot <week>/<session>          attach to a specific slot
          --notes "..."                    free text
          --week                           with `next`, show the whole week
          --why                            with `paces`, what each effort is for
          --last                           with `share`, the most recent run instead of the plan
          --ending <date>                  with `demo`, pin the last day of the history
          --force                          with `plan delete` or `demo`, mean it
          --effort strong|good|patchy      with `demo`, how well the invented runner trains
          --seed <n>                       with `demo`, the same number gives the same history
          --yes                            with `create`, do not ask before writing

        steady help <command> for the longer version of log, test, gate, demo or create.
        """.trimIndent()
    )
}

private val TOPICS = mapOf(
    "share" to """
        steady share [--last] [--run <id>]

        Progress as plain text, printed. Pipe it wherever it is going:

          steady share | pbcopy
          steady share --last | pbcopy

        With no arguments it is the whole plan: where you are, how many weeks and runs and
        kilometres, every check-up in order with what each one took off the last, and what
        your easy pace has done at the same effort -- which is the number that moves first
        and the one worth showing somebody who asks whether any of this is working.

        --last is the run you logged most recently; --run takes an id from the cardio file.
        One session, four lines: what it was, what it came to, and where in the plan it sat.

        Text rather than a picture, deliberately. It pastes into a message, it stays readable
        at any size, it can be searched a year later, and nothing about it needs this app to
        open it. There is no app name in it and no link: somebody sharing a run is telling a
        friend what they did, not forwarding an advertisement.
    """.trimIndent(),

    "today" to """
        steady today [--quiet]

        Two lines: what today is for, and where that is in the plan. The question people
        actually ask, which is not the one `next` answers.

        `next` says what the next unfinished session is -- a fact about the plan, and true
        the instant you finish the session before it. `today` adds the only thing the plan
        knows that the queue does not, which is recovery:

          Rest today
            You have run today. Two 8-minute steady blocks is next.
            Phase 2 of 6, week 1
            due from 2027-03-14

        Rest is never logged and never has to be. It is inferred from what you ran: you have
        run today, or you ran yesterday on a plan that asks for three a week, or the next
        session is hard and the last hard one was inside forty-eight hours. If an easy run is
        still owed in the week, that is offered instead of a rest day.

        A session that is due stays due. Away for a fortnight, unwell for a week: the same
        session, the same words, and nothing anywhere counting the days. Being unable to
        train is a normal part of training and an app that tallies it is one people stop
        opening.

        --quiet prints the two lines without the session underneath, for a status bar or a
        shell prompt.
    """.trimIndent(),

    "log" to """
        steady log <distance> <time> [options]

          steady log 7.2km 52:30 --felt 3
          steady log 7200m 52:30 --date yesterday
          steady log 5k 31:10 --partial --notes "calf tightened at 4 km"
          steady log 6km 40:00 --extra

        Distance takes km (7.2km, 7.2, 5k), metres (7200m) or miles (4.5mi).
        Time takes mm:ss or h:mm:ss.

        The run attaches to the next thing the current week wants -- required slots before
        the optional one -- and the choice is printed. Use --slot to override it, or --extra
        for a run that is not part of the plan: an extra counts towards the month and
        advances nothing.

        --partial records a session that was started and cut short. It still counts as a run
        and still advances the week, but it does not satisfy a gate that asks for the session
        to be completed in full, which is the difference between doing 20 minutes at Steady
        and nearly doing it.
    """.trimIndent(),

    "test" to """
        steady test <test-id> <time> [options]

          steady test t5k 36:52
          steady test t5k 38:10 --invalid --notes "34 degrees, wrong route"
          steady test b1k 5:58

        Writes three rows: the run itself, the result, and -- when the current week was
        waiting for the session the test is taken inside -- the link that completes that
        slot. Then it re-prices the whole pace card, because every pace in the plan is an
        offset from this number.

        --invalid keeps a compromised check-up in the history and out of the pace card. A
        test run in the heat, on the wrong route, or with a chest infection is a real thing
        that happened and a terrible thing to price six weeks of training from.
    """.trimIndent(),

    "create" to """
        steady create [--add-block]

        The method in docs/plan-method.md, with the arithmetic done for you. Six questions,
        then it shows you the block it would write -- every week, the gate, and the paces
        that fall out of your check-up -- and asks once before writing anything.

        A block, not a plan. A plan written in January for May is fiction: it assumes a
        fitness level you have not reached and a life you have not lived. So `create` writes
        the measuring phase and the first six-week block, and `--add-block` is what you run
        at a gate, with the check-up you have just taken:

          steady create
          steady create --add-block

        --add-block prices the gate from your most recent valid check-up and takes the next
        theme off the ladder, because the order is the plan: easy base, steady, short fast,
        goal pace, long goal pace, specific. Each rung needs the one below it. Override
        either with --test mm:ss and --theme <name> if you have a reason.

        Every answer can be a flag instead of a prompt, which is what makes it scriptable:

          steady create --id sub30-5k --name "Five under thirty"               --goal-distance 5k --goal-pace 6:00 --test 35:00               --runs 3 --long-run 45 --yes

        What it writes is an ordinary plan file. Nothing it produces is anything you could
        not have written by hand -- that is the constraint the creator is built under, and
        the reason the JSON is still the contract.
    """.trimIndent(),

    "demo" to """
        steady demo [--weeks 26] [--effort good] [--seed 1] [--from YYYY-MM-DD]
                    [--ending YYYY-MM-DD]

        Fills the folder with an invented training history for the plan you are running, so
        there is something to look at on the dashboard before six months have passed.

        It is not random data. It drives the real engine: for each day it folds the log it
        has built so far, asks what is next, logs that, and at each gate decides the way the
        rules say to. So it exercises the week queue, the extensions, the capability gates
        and the pace card in the order a person would -- and it is the quickest way to find
        out whether a plan you have just written can actually be completed.

        Check-up times come from the plan's own expected outcomes, so the history agrees
        with what the plan predicted:

          --effort strong    hits the fast end of every prediction, does every optional run
          --effort good      lands on the prediction, passes each gate first time
          --effort patchy    misses first attempts, skips sessions, extends phases

        Same --seed, same history -- and with --ending, the same dates too. The history
        normally slides to finish two days ago, which is what you want when you are looking
        at it; --ending pins the last day instead, which is what you want when the output has
        to be identical tomorrow.

        Refuses to run over a folder that already has real sessions logged against the plan,
        because invented history mixed into a real one cannot be told apart from it
        afterwards.
    """.trimIndent(),

    "gate" to """
        steady gate [--decide advance|extend]

        Judges the current phase against the criteria the plan wrote down before the phase
        started, and prints each one with its own mark:

          [x] met      [~] inside the tolerance      [ ] missed      [.] not decidable yet

        Nothing is decided automatically. "Missed by 1.8%, advance anyway" and "missed by 6%,
        repeat three weeks" are both correct readings of the same log, so which one happened
        is recorded as a decision rather than inferred -- that is what --decide writes.

        A gate that reads 'not decidable yet' is usually waiting on the phase's volume: the
        early-pass rule. Hitting the time in week four with nine runs in the phase means you
        tested fresh, not that you built anything.
    """.trimIndent(),
)
