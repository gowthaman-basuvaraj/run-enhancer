package com.gowthaman.steady.logic

import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.SessionDef
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.today
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/**
 * What to do today, which is a different question from what is next in the plan.
 *
 * The fold answers "what is the next unfinished slot". That is the right answer to a
 * question nobody asks at seven in the morning: log the long run and it will immediately say
 * the hard session is next, which is true of the plan and wrong about today.
 *
 * This adds the only thing the plan knows that the queue does not -- recovery -- and answers
 * the question actually being asked: *is today a running day, and if so which one*.
 *
 * Two things it deliberately does not do. It never nags: a session that is due stays due,
 * with no decay, no countdown and no mention of how long it has been waiting, because being
 * unwell for a week is a normal part of training and an app that tallies it is one people
 * stop opening. And it never needs to be told about a rest day: rest is inferred from what
 * was logged, so the only thing you ever have to tell this app is that you ran.
 */
object Advisor {

    /** The plan's own rule, in every plan's notes: 48 hours between hard efforts. */
    const val HARD_GAP_DAYS = 2

    /**
     * Past this, a long run is a hard session for recovery purposes.
     *
     * The half-marathon plan says it outright -- "the long run counts as hard once it passes
     * two hours" -- and it is true below that too; 100 minutes is where it starts to cost a
     * day rather than an afternoon.
     */
    const val LONG_RUN_HARD_MIN = 100

    enum class Kind {
        /** Go and run this. */
        RUN,

        /** Not today. [Advice.session] is still what comes next. */
        REST,

        /** The phase is over and the gate is waiting on a decision. */
        DECIDE,

        /** The plan is finished. */
        DONE,

        /** No plan in the folder, or no folder. */
        NOTHING,
    }

    data class Advice(
        val kind: Kind,
        /** What is next, whether or not today is the day for it. */
        val session: SessionDef? = null,
        val slot: SlotRef? = null,
        /** One line, big: "Long easy run, 70 minutes" or "Rest today". */
        val headline: String,
        /** One line, small: why, or what it is for. */
        val detail: String,
        /** The earliest day [session] is due. Null when it is due now. */
        val readyOn: LocalDate? = null,
        /** Where in the plan this is, for the second line of a notification. */
        val where: String? = null,
    ) {
        val running: Boolean get() = kind == Kind.RUN
    }

    /**
     * Today's answer.
     *
     * [today] is passed in rather than read, because a notification posted at four in the
     * morning and an app opened at seven have to agree about what day it is.
     */
    fun advise(state: PlanState?, log: Log, today: LocalDate = today()): Advice {
        if (state == null) {
            return Advice(
                kind = Kind.NOTHING,
                headline = "No plan yet",
                detail = "Import one and this becomes the next thing to run.",
            )
        }

        val where = position(state)

        when (val at = state.position) {
            is Position.Finished -> return Advice(
                kind = Kind.DONE,
                headline = "Plan finished",
                detail = state.plan.goal.statement,
                where = where,
            )

            is Position.AwaitingDecision -> return Advice(
                kind = Kind.DECIDE,
                headline = "The gate is waiting",
                detail = when (at.verdict) {
                    is GateVerdict.NotReady -> at.verdict.missing.firstOrNull()
                        ?: "Something is still outstanding."
                    is GateVerdict.Miss -> "Missed. Repeat the last three weeks, or advance anyway."
                    else -> "Passed. Move on to the next phase."
                },
                where = where,
            )

            is Position.InWeek -> Unit
        }

        val week = state.currentWeek ?: return Advice(
            kind = Kind.NOTHING,
            headline = "Nothing queued",
            detail = "The plan has no week waiting.",
            where = where,
        )

        // A check-up takes precedence over everything else in its week: it is the only
        // session the week is really for, and it needs the rest days around it more than any
        // other.
        val pending = week.pendingTest ?: week.nextRunnable
        val next = pending ?: return Advice(
            kind = Kind.REST,
            headline = "Week complete",
            detail = "Nothing left in this week. The next one starts when you run again.",
            where = where,
        )

        val slot = SlotRef(week.occurrence.phase.id, week.week.id, next.session.id)
        val title = next.session.title
        val intent = next.session.intent ?: state.plan.goal.statement

        val lastRun = lastRunDate(state.plan, log)
        val lastHard = lastHardDate(state.plan, log)

        // 1. Already run today. The one rule nobody argues with.
        if (lastRun == today) {
            return Advice(
                kind = Kind.REST,
                session = next.session,
                slot = slot,
                headline = "Rest today",
                detail = "You have run today. $title is next.",
                readyOn = today.plus(1, DateTimeUnit.DAY),
                where = where,
            )
        }

        // 2. A day off between runs, on a plan that asks for three a week or fewer. At that
        //    frequency there are four rest days in the week and no reason to use two of them
        //    back to back.
        val restDays = clearDaysBetweenRuns(state)
        val sinceRun = lastRun?.daysUntil(today) ?: Int.MAX_VALUE
        if (sinceRun <= restDays) {
            return Advice(
                kind = Kind.REST,
                session = next.session,
                slot = slot,
                headline = "Rest today",
                detail = "You ran yesterday. On ${runsLabel(state)} the day after is a rest day. " +
                    "$title is next.",
                readyOn = lastRun?.plus(restDays + 1, DateTimeUnit.DAY),
                where = where,
            )
        }

        // 3. Forty-eight hours between hard efforts. If an easy run is still owed this week,
        //    that is what today is for; otherwise today is a rest day.
        val sinceHard = lastHard?.daysUntil(today) ?: Int.MAX_VALUE
        if (isHard(next.session) && sinceHard < HARD_GAP_DAYS) {
            // Forty-eight hours is two days elapsed, which is the comparison below.

            val easy = week.remaining.firstOrNull { it !== next && !isHard(it.session) }
            val dueOn = lastHard?.plus(HARD_GAP_DAYS, DateTimeUnit.DAY)
            return if (easy != null) {
                Advice(
                    kind = Kind.RUN,
                    session = easy.session,
                    slot = SlotRef(week.occurrence.phase.id, week.week.id, easy.session.id),
                    headline = easy.session.title,
                    detail = "$title needs another day after your last hard one, and this week " +
                        "still owes you this.",
                    where = where,
                )
            } else {
                Advice(
                    kind = Kind.REST,
                    session = next.session,
                    slot = slot,
                    headline = "Rest today",
                    detail = "Forty-eight hours between hard efforts. $title is next" +
                        (dueOn?.let { ", from $it" } ?: "") + ".",
                    readyOn = dueOn,
                    where = where,
                )
            }
        }

        // 4. Go and run.
        return Advice(
            kind = Kind.RUN,
            session = next.session,
            slot = slot,
            headline = title,
            detail = intent,
            where = where,
        )
    }

    // ------------------------------------------------------------------ pieces

    /** "Phase 2 of 6, week 3" -- enough to know where you are without opening anything. */
    fun position(state: PlanState): String {
        val phase = state.currentPhase ?: return state.plan.name
        val number = state.plan.displayNumber(phase.phase)
        val head = if (number == 0) "Phase 0" else "Phase $number of ${state.plan.trainingPhases.size}"
        val week = state.currentWeek ?: return "$head, all weeks done"
        return "$head, week ${week.occurrence.number}"
    }

    /**
     * A hard session is one that costs a recovery day.
     *
     * Steady, fast, goal pace and a check-up, always. A long easy run once it is long enough
     * to be a session rather than an afternoon.
     */
    fun isHard(session: SessionDef): Boolean = when (session.kind) {
        SessionKind.STEADY, SessionKind.FAST, SessionKind.GOAL, SessionKind.TEST -> true
        SessionKind.LONG -> runningMinutes(session) >= LONG_RUN_HARD_MIN
        SessionKind.EASY, SessionKind.REST -> false
    }

    /** Minutes of running in a session, ignoring the walking at either end. */
    private fun runningMinutes(session: SessionDef): Int =
        session.steps.sumOf { step ->
            when (step.kind) {
                com.gowthaman.steady.data.StepKind.RUN -> (step.durationSec ?: 0)
                com.gowthaman.steady.data.StepKind.REPEAT ->
                    (step.times ?: 1) * step.steps.sumOf { it.durationSec ?: 0 }
                else -> 0
            }
        } / 60

    /**
     * Clear days between any two runs -- days off, not days elapsed.
     *
     * One on a plan asking for three a week or fewer: at that frequency there are four rest
     * days in the week and no reason to spend two of them back to back. None above that,
     * where consecutive easy days are part of how the volume is reached at all.
     *
     * **Not a setting, and not to be made one.** The day somebody wants to turn this off is
     * the day it is doing its job: feeling strong is a reason to run the next session well,
     * not a reason to run it sooner. Adaptation happens on the rest day, and the runner who
     * is sure they do not need one is making a judgement from exactly the state that makes
     * the judgement unreliable. The rule is cheap to obey and expensive to be wrong about --
     * a skipped rest day buys one session and can cost a season.
     *
     * It is advice, not a lock: the session underneath is still startable. The app says what
     * it thinks and then stops talking, which is the most it should ever do.
     */
    private fun clearDaysBetweenRuns(state: PlanState): Int {
        val perWeek = state.currentPhase?.phase?.runsPerWeek?.max
            ?: state.plan.phases.mapNotNull { it.runsPerWeek?.max }.maxOrNull()
            ?: 3
        return if (perWeek <= 3) 1 else 0
    }

    private fun runsLabel(state: PlanState): String {
        val perWeek = state.currentPhase?.phase?.runsPerWeek
        val min = perWeek?.min ?: 2
        val max = perWeek?.max ?: 3
        return if (min == max) "$min runs a week" else "$min to $max runs a week"
    }

    /** The last day anything was run, linked to the plan or not. An extra still counts. */
    fun lastRunDate(plan: Plan, log: Log): LocalDate? = log.runs.maxOfOrNull { it.date }

    /**
     * The last day a hard session was run.
     *
     * Only linked runs can be judged: an unattached run is a real run and nothing here knows
     * what it was, so it counts towards "you ran today" and not towards "that was hard". The
     * alternative is guessing from pace, which would be the app inventing something.
     */
    fun lastHardDate(plan: Plan, log: Log): LocalDate? = log.links
        .asSequence()
        .filter { it.planId == plan.id && it.status != LinkStatus.SKIPPED }
        .mapNotNull { link -> plan.session(link.sessionId)?.let { link.date to it } }
        .filter { (_, session) -> isHard(session) }
        .maxOfOrNull { (date, _) -> date }
}
