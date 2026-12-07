package com.gowthaman.steady.cli

import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.SessionDef
import com.gowthaman.steady.data.StepKind
import com.gowthaman.steady.data.fmt
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.logic.CriterionResult
import com.gowthaman.steady.logic.Dashboard
import com.gowthaman.steady.logic.GateVerdict
import com.gowthaman.steady.logic.PaceCard
import com.gowthaman.steady.logic.PhaseProgress
import com.gowthaman.steady.logic.SessionTimelines
import com.gowthaman.steady.logic.SlotProgress
import com.gowthaman.steady.logic.WeekProgress

/**
 * How the CLI prints things.
 *
 * Kept away from [main] because every one of these is also the answer to "what should the
 * app's screen say", and the wording is worth being able to read in one place. Two rules
 * hold throughout: numbers line up in columns, and nothing is printed that the user did not
 * do -- no scores, no estimates, no encouragement.
 */
object Output {

    private const val LABEL = 11

    fun label(text: String): String = text.padEnd(LABEL)

    fun blank(): String = " ".repeat(LABEL)

    /**
     * "Phase 2 of 6 - Learn what Steady feels like".
     *
     * One function so the heading and the status line can never disagree about how the
     * phases are counted.
     */
    fun phaseLabel(plan: Plan, phase: com.gowthaman.steady.data.Phase): String {
        val number = plan.displayNumber(phase)
        return if (number == 0) "Phase 0 - ${phase.name}"
        else "Phase $number of ${plan.trainingPhases.size} - ${phase.name}"
    }

    /** The phase label plus where in it you are. */
    fun heading(plan: Plan, progress: PhaseProgress, week: WeekProgress?): List<String> {
        val left = phaseLabel(plan, progress.phase)
        val right = week?.let {
            // "week 7 of 6" reads like a bug. Inside an extension the useful fact is which
            // week is coming round again.
            if (it.occurrence.repeated) {
                val original = progress.phase.weeks.indexOfFirst { w -> w.id == it.week.id } + 1
                "week ${it.occurrence.number}, repeating week $original"
            } else {
                "week ${it.occurrence.number} of ${progress.phase.weeks.size}"
            }
        } ?: "all weeks done"
        return listOf(pair(left, right), "  ${progress.phase.intent}")
    }

    /** Two strings on one line, the second right-aligned to 78 columns. */
    fun pair(left: String, right: String): String {
        val gap = (78 - left.length - right.length).coerceAtLeast(2)
        return left + " ".repeat(gap) + right
    }

    /**
     * A session and whether the week needs it.
     *
     * Not "slot 1": the slot's number is its drop order, so in a test week the check-up is
     * slot 1 and still the second thing you do. Required or optional is the only part of it
     * the reader has to act on.
     */
    fun slotLine(slot: SlotProgress): String {
        val kind = if (slot.slot.optional) "optional - the first thing to drop" else "required"
        return "${slot.session.title}  ($kind)"
    }

    /** A session as its steps, with the paces already resolved. */
    fun session(session: SessionDef, card: PaceCard, indent: String = "  "): List<String> {
        val timeline = SessionTimelines.of(session, card)
        val out = ArrayList<String>()
        session.intent?.let { out.add("$indent$it") }

        var lastRep: Int? = null
        timeline.steps.forEach { step ->
            if (step.repIndex != null && step.repIndex != lastRep) {
                out.add("$indent  ${step.repLabel}")
                lastRep = step.repIndex
            }
            val seconds = step.durationSec
            val metres = step.distanceM
            val measure = when {
                seconds != null -> formatTime(seconds).padStart(7)
                metres != null -> metres(metres).padStart(7)
                step.kind == StepKind.PICKUPS -> "x${step.count ?: 1}".padStart(7)
                else -> "".padStart(7)
            }
            val pace = step.paceText?.let { " $it /km" } ?: ""
            val zone = step.zoneLabel?.let { "[$it]" } ?: ""
            val detail = listOf(zone, pace.trim()).filter { it.isNotBlank() }.joinToString(" ")
            out.add("$indent$measure  ${step.label.padEnd(34)}$detail".trimEnd())
            step.cue?.let { out.add("$indent${" ".repeat(9)}$it") }
        }
        out.add("$indent${"".padStart(7)}  about ${timeline.totalMin} minutes, door to door")
        return out
    }

    fun metres(m: Int): String = if (m % 1000 == 0) "${m / 1000} km" else "$m m"

    /**
     * The vocabulary, spelled out: what each effort feels like and what it is for.
     *
     * The same table the written plan opens with, and the same one the app's settings show.
     * It comes out of the plan file, so a plan that uses a word slightly differently says so
     * itself rather than being overruled by a sentence compiled into the tool.
     */
    fun words(card: PaceCard): List<String> {
        val out = ArrayList<String>()
        card.zones.forEachIndexed { i, zone ->
            if (i > 0) out.add("")
            val range = zone.range
            val pace = when {
                zone.untimed -> "no pace"
                range != null -> range.text + " /km"
                else -> ""
            }
            out.add((zone.label + "  " + pace).trimEnd())
            zone.breathTest?.let { out.add("  $it") }
            zone.purpose?.let { out.add("  $it") }
        }
        return out
    }

    fun paceCard(card: PaceCard): List<String> {
        val out = ArrayList<String>()
        val from = if (card.fromFallback) {
            "no check-up yet, so these are the plan's starting guess"
        } else {
            "anchored on ${card.anchoredOn}, ${formatTime(card.anchorSec)}"
        }
        out.add(pair("Pace card", from))

        // Widths come from the content: a plan is free to call a zone "Quick and relaxed",
        // and a fixed column would have cut it in half.
        val names = listOf("Test") + card.zones.map { it.label }
        val width = names.maxOf { it.length } + 2
        val paceWidth = card.zones.mapNotNull { it.range?.text?.length }.maxOrNull() ?: 5

        out.add("Test".padEnd(width) + formatTime(card.testPaceSec).padStart(paceWidth) + " /km")
        card.zones.forEach { zone ->
            val pace = zone.range?.text?.padStart(paceWidth) ?: "-".padStart(paceWidth)
            val unit = if (zone.range == null) "    " else " /km"
            val note = when {
                zone.fixedPace -> "the target; it does not move with the anchor"
                else -> zone.breathTest.orEmpty()
            }
            out.add((zone.label.padEnd(width) + pace + unit + "  " + note).trimEnd())
        }
        return out
    }

    fun gate(verdict: GateVerdict): List<String> {
        if (verdict is GateVerdict.NoGate) {
            return listOf("${label("Gate")}none - this phase measures, it does not test")
        }
        val out = ArrayList<String>()
        out.add("${label("Gate")}${verdictLine(verdict)}")
        verdict.results.forEach { out.add("${blank()}${mark(it.outcome)} ${it.detail}") }
        return out
    }

    fun verdictLine(verdict: GateVerdict): String = when (verdict) {
        is GateVerdict.NoGate -> "none"
        is GateVerdict.Pass -> "passed"
        is GateVerdict.PassWithinTolerance ->
            "passed - missed by ${verdict.byPct.fmt(1)}%, which is weather, not fitness"
        is GateVerdict.Miss ->
            "missed" + (verdict.byPct?.let { " by ${it.fmt(1)}%" } ?: "")
        is GateVerdict.NotReady -> "not decidable yet"
    }

    private fun mark(outcome: CriterionResult.Outcome): String = when (outcome) {
        CriterionResult.Outcome.MET -> "[x]"
        CriterionResult.Outcome.WITHIN_TOLERANCE -> "[~]"
        CriterionResult.Outcome.MISSED -> "[ ]"
        CriterionResult.Outcome.NOT_YET -> "[.]"
    }

    // ------------------------------------------------------------------ dashboard

    /**
     * The whole picture, in a screen's worth of lines.
     *
     * Every number here is something that was done or something arithmetic on what was
     * done. There is no score, no readiness and no grade -- the one forward-looking line is
     * the rate of improvement, and it says out loud that it is arithmetic rather than a
     * promise.
     */
    fun dashboard(board: Dashboard, plan: Plan): List<String> {
        val out = ArrayList<String>()

        val phase = board.state.currentPhase
        out.add(
            label("Position") + when {
                board.state.finished -> "finished"
                phase == null -> "not started"
                else -> phaseLabel(plan, phase.phase) + ", " + (
                    board.state.currentWeek?.let { week ->
                        // "week 9 of 6" reads like a bug. Inside an extension the useful
                        // fact is which week is coming round again.
                        if (week.occurrence.repeated) {
                            val original = phase.phase.weeks
                                .indexOfFirst { it.id == week.week.id } + 1
                            "week ${week.occurrence.number}, repeating week $original"
                        } else {
                            "week ${week.occurrence.number} of ${phase.phase.weeks.size}"
                        }
                    } ?: "all weeks done"
                    )
            }
        )

        val p = board.progress
        out.add(
            label("Progress") + bar(p.fraction, 22) + " " + p.percent.toString().padStart(3) + "%" +
                "  ${p.weeksDone} of ${p.weeksQueued} weeks, ${p.phasesDone} phase" +
                (if (p.phasesDone == 1) "" else "s") + " done, ${p.runsLogged} runs" +
                if (p.extensions > 0) ", ${p.extensions} extension" + (if (p.extensions == 1) "" else "s") else ""
        )

        val m = board.thisMonth
        out.add(
            label("Month") + "${m.runs} runs of ${m.wantedMin}-${m.wantedMax} wanted" +
                "   ${m.km.fmt(1)} km   ${hours(m.minutes)}"
        )
        // A shortfall on the 4th of the month is not news. Say it once the month is mostly
        // gone, and until then say how much of it is left.
        if (m.shortfall > 0) {
            out.add(
                blank() + if (board.daysLeftInMonth > 8) {
                    "${board.daysLeftInMonth} days left in the month."
                } else {
                    "${m.shortfall} short of the band, ${board.daysLeftInMonth} days left. " +
                        "Twelve a month is a third more training than eight."
                }
            )
        }

        val c = board.consistency
        out.add(
            label("Weeks") + "${c.weeksWithTwoRuns} of the last ${c.weeksCounted} had two runs, " +
                "${c.weeksWithAnyRun} had one. Longest gap ${c.longestGapDays} days."
        )

        out.add(label("Totals") + "${board.totalKm.fmt(0)} km on this plan, longest run ${board.longestRunKm.fmt(1)} km")

        board.projection?.let { pr ->
            out.add(
                label("Rate") + when {
                    pr.atGoal -> "already at goal pace."
                    !pr.improving -> "flat across ${pr.fromTests} check-ups. Look at recovery and easy-run pace before adding work."
                    else -> "${pr.secPerKmPerMonth.fmt(1)} s/km per month across ${pr.fromTests} check-ups"
                }
            )
            if (pr.improving && !pr.atGoal) {
                val months = pr.monthsToGoal
                out.add(
                    blank() + "At that rate ${formatTime(pr.goalSecPerKm)}/km is about " +
                        (months?.fmt(1) ?: "?") + " months away. Arithmetic on your own times, not a promise."
                )
            }
        }

        out.add("")
        out.addAll(gate(board.gate))

        if (board.months.any { it.runs > 0 }) {
            out.add("")
            out.add("Month        runs      km    time")
            val peak = board.months.maxOf { it.runs }.coerceAtLeast(1)
            board.months.forEach { month ->
                out.add(
                    month.month.toString().padEnd(11) +
                        month.runs.toString().padStart(5) + "  " +
                        month.km.fmt(1).padStart(6) + "  " +
                        hours(month.minutes).padStart(6) + "  " +
                        "#".repeat(month.runs * 14 / peak)
                )
            }
        }

        if (board.anchorHistory.isNotEmpty()) {
            out.add("")
            out.add(plan.anchorTest?.name ?: "Check-ups")
            board.anchorHistory.forEach { point ->
                val delta = point.deltaSec?.let {
                    if (it >= 0) "  ${formatTime(it)} faster" else "  ${formatTime(-it)} slower"
                } ?: ""
                val invalid = if (!point.result.valid) "  (not counted)" else ""
                out.add(
                    "  ${point.result.date}  ${formatTime(point.result.durationSec).padStart(8)}  " +
                        "${formatTime(point.result.paceSecPerKm)}/km$delta$invalid"
                )
            }
        }

        if (board.easyPace.isNotEmpty()) {
            out.add("")
            out.add("Easy pace by month - the same breathing covering more ground")
            board.easyPace.forEach { point ->
                out.add("  ${point.month}  ${formatTime(point.secPerKm).padStart(8)}/km  from ${point.runs} runs")
            }
        }

        return out
    }

    /** "7h 53m", which is how a person says a month of running. */
    fun hours(minutes: Int): String {
        val h = minutes / 60
        val m = minutes % 60
        return if (h > 0) "${h}h ${m}m" else "${m}m"
    }

    /** A progress bar, because a percentage alone does not show how far there is to go. */
    fun bar(fraction: Double, width: Int): String {
        val filled = (fraction.coerceIn(0.0, 1.0) * width).toInt()
        return "[" + "#".repeat(filled) + ".".repeat(width - filled) + "]"
    }

    fun week(progress: WeekProgress): List<String> {
        val out = ArrayList<String>()
        progress.slots.forEach { slot ->
            val state = when (slot.link?.status) {
                LinkStatus.DONE -> "done"
                LinkStatus.PARTIAL -> "cut short"
                LinkStatus.SKIPPED -> "skipped"
                null -> if (slot.slot.optional) "optional" else "to do"
            }
            val on = slot.link?.date?.let { " on $it" } ?: ""
            out.add("${blank()}${state.padEnd(10)}${slot.session.title}$on")
        }
        return out
    }
}
