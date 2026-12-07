package com.gowthaman.steady.logic

import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.fmt
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.data.readable

/**
 * Progress, as text somebody else can read.
 *
 * Plain text rather than an image, for the same reason Uncomplicated shares text: it pastes
 * into a message, an email or your own notes, it stays readable at any size, it can be
 * searched later, and nothing about it needs this app to open it.
 *
 * Built here rather than in either front end so the phone and the laptop say the same thing,
 * and so the wording is somewhere it can be read in one piece and argued with.
 *
 * Two rules about tone. Nothing is embellished -- the numbers are the ones in the log, and
 * there is no adjective anywhere. And nothing is advertised: no app name, no link, no
 * footer. Somebody sharing a run is telling a friend what they did, not forwarding a
 * promotion on this app's behalf.
 */
object Share {

    /**
     * One session, as four lines at most.
     *
     * What it was, what it came to, and where in the plan it sat. A run with no slot behind
     * it -- a parkrun, a run with a friend -- loses the last part and keeps the rest, which
     * is the whole of what there is to say about it.
     */
    fun activity(
        plan: Plan?,
        run: RunEntry,
        link: SlotLink? = null,
        state: PlanState? = null,
    ): String = buildString {
        val session = link?.sessionId?.let { plan?.session(it) }

        // A session title if there is one; otherwise whatever was typed in the notes, which
        // for an unattached run is the only thing anybody wrote about it. "Run" is the last
        // resort rather than the default.
        appendLine(session?.title ?: run.notes.takeIf { it.isNotBlank() } ?: "Run")

        val km = run.distanceKm
        val pace = run.paceSecPerKm
        append(run.date.readable())
        if (km != null && km > 0) {
            append(" - ").append(km.fmt(2)).append(" km in ").append(formatTime(run.durationSec))
            if (pace != null) append(", ").append(formatTime(pace)).append("/km")
        } else {
            append(" - ").append(formatTime(run.durationSec))
        }
        if (link?.status == LinkStatus.PARTIAL) append(" (cut short)")
        appendLine()

        link?.felt?.takeIf { it in 1..5 }?.let {
            appendLine("Felt $it out of 5.")
        }

        if (plan != null && link != null) {
            appendLine()
            appendLine(where(plan, link, state))
            appendLine(plan.goal.statement)
        }
    }.trimEnd()

    /**
     * The whole plan so far.
     *
     * The shape of it, the check-ups in order, and what the easy pace has done -- which is
     * the number that moves first and the one worth showing somebody who asks whether any of
     * this is working.
     */
    fun progress(board: Dashboard): String = buildString {
        val plan = board.plan
        appendLine(plan.name)
        appendLine(plan.goal.statement)
        appendLine()

        val phase = board.state.currentPhase
        if (board.state.finished) {
            appendLine("Finished.")
        } else if (phase != null) {
            val number = plan.displayNumber(phase.phase)
            val head = if (number == 0) {
                "Phase 0 - ${phase.phase.name}"
            } else {
                "Phase $number of ${plan.trainingPhases.size} - ${phase.phase.name}"
            }
            val week = board.state.currentWeek
            appendLine(
                if (week == null) head else "$head, week ${week.occurrence.number} of ${phase.phase.weeks.size}"
            )
        }

        val p = board.progress
        appendLine(
            "${p.weeksDone} of ${p.weeksQueued} weeks, ${p.runsLogged} runs, " +
                "${board.totalKm.fmt(0)} km" +
                if (p.extensions > 0) {
                    ", ${p.extensions} extension" + (if (p.extensions == 1) "" else "s")
                } else {
                    ""
                }
        )
        appendLine("Longest run ${board.longestRunKm.fmt(1)} km.")

        if (board.anchorHistory.isNotEmpty()) {
            appendLine()
            appendLine(plan.anchorTest?.name ?: "Check-ups")
            board.anchorHistory.forEach { point ->
                val line = StringBuilder()
                line.append("  ").append(point.result.date.toString())
                line.append("  ").append(formatTime(point.result.durationSec).padStart(8))
                line.append("  ").append(formatTime(point.result.paceSecPerKm)).append("/km")
                point.deltaSec?.let {
                    line.append(if (it >= 0) "  ${formatTime(it)} faster" else "  ${formatTime(-it)} slower")
                }
                if (!point.result.valid) line.append("  (not counted)")
                appendLine(line)
            }
        }

        val easy = board.easyPace
        if (easy.size >= 2) {
            val first = easy.first()
            val last = easy.last()
            appendLine()
            appendLine(
                "Easy pace ${formatTime(first.secPerKm)}/km in ${first.month.readable()} to " +
                    "${formatTime(last.secPerKm)}/km in ${last.month.readable()}, at the same effort."
            )
        }

        board.projection?.let { pr ->
            if (pr.improving && !pr.atGoal && pr.monthsToGoal != null) {
                appendLine()
                appendLine(
                    "${pr.secPerKmPerMonth.fmt(1)} seconds a kilometre per month across " +
                        "${pr.fromTests} check-ups. At that rate ${formatTime(pr.goalSecPerKm)}/km " +
                        "is about ${pr.monthsToGoal.fmt(1)} months away."
                )
            }
        }
    }.trimEnd()

    private fun where(plan: Plan, link: SlotLink, state: PlanState?): String {
        val phase = plan.phasesById[link.phaseId] ?: return plan.name
        val number = plan.displayNumber(phase)
        val head = if (number == 0) "Phase 0" else "Phase $number of ${plan.trainingPhases.size}"
        // The week as the plan numbers it, not as the queue does: a reader does not need to
        // know that week four came round twice.
        val week = phase.weeks.indexOfFirst { it.id == link.weekId } + 1
        return if (week > 0) "$head - ${phase.name}, week $week" else "$head - ${phase.name}"
    }
}
