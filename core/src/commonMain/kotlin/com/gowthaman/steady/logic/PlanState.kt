package com.gowthaman.steady.logic

import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Phase
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SessionDef
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.Slot
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.Step
import com.gowthaman.steady.data.StepKind
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Week
import kotlinx.datetime.LocalDate

/**
 * One appearance of a week in the queue.
 *
 * A week repeated by an extension appears twice, with the same [Week] and a different
 * [pass]. That is why the queue is a list of occurrences rather than a list of weeks: "week
 * 4, second time around" is a real position in a plan and needs somewhere to live.
 */
data class WeekOccurrence(
    val phase: Phase,
    val week: Week,
    /** 1 the first time, 2 on the first extension, and so on. */
    val pass: Int,
    /** 1-based position in the phase's queue, counting repeats. */
    val number: Int,
) {
    val repeated: Boolean get() = pass > 1
}

/** A slot, and the run that satisfied it if there is one. */
data class SlotProgress(
    val slot: Slot,
    val session: SessionDef,
    val link: SlotLink?,
    val run: RunEntry?,
) {
    val satisfied: Boolean get() = link != null
    val completedInFull: Boolean get() = link?.status == LinkStatus.DONE
}

data class WeekProgress(
    val occurrence: WeekOccurrence,
    val slots: List<SlotProgress>,
) {
    val week: Week get() = occurrence.week

    /** Finished when every required slot is satisfied. The optional one is a bonus. */
    val complete: Boolean get() = slots.none { !it.slot.optional && !it.satisfied }

    val started: Boolean get() = slots.any { it.satisfied }

    /**
     * What is left to do, in the order to do it.
     *
     * Array order, which is the week as it was written -- the easy run before the check-up
     * in a test week, because that is the order they belong in. Required slots come first;
     * priority is the *drop* order for a short week, not the running order, and sorting by
     * it here once put a check-up ahead of the easy run meant to precede it.
     */
    val remaining: List<SlotProgress>
        get() = slots.filter { !it.satisfied }.sortedBy { if (it.slot.optional) 1 else 0 }

    val firstDate: LocalDate? get() = slots.mapNotNull { it.link?.date }.minOrNull()

    /**
     * The next slot an ordinary run can satisfy.
     *
     * Never a check-up. A test result is what a gate is judged on, and logging a run does
     * not write one -- so quietly consuming the slot would leave the phase unable to pass
     * its own gate. The rule lives here rather than in the CLI or the app, because both
     * need it and neither should be the place it is remembered.
     */
    val nextRunnable: SlotProgress?
        get() = remaining.firstOrNull { it.session.kind != SessionKind.TEST }

    /** The check-up this week is waiting for, when that is the only thing left. */
    val pendingTest: SlotProgress?
        get() = remaining.firstOrNull()?.takeIf { it.session.kind == SessionKind.TEST }
}

/** Where a logged run belongs: one slot of one week of one phase. */
data class SlotRef(
    val phaseId: String,
    val weekId: String,
    val sessionId: String,
)

data class PhaseProgress(
    val phase: Phase,
    val weeks: List<WeekProgress>,
    val extensionsUsed: Int,
    val advanced: Boolean,
) {
    val complete: Boolean get() = weeks.all { it.complete }
    val started: Boolean get() = weeks.any { it.started }

    /**
     * Behind you.
     *
     * Not the same as [advanced]: a phase with no gate decides nothing and so never gets an
     * advance event written for it, which made the measuring phase show as "started" forever
     * on the plan screen. Complete, and either decided or with nothing to decide.
     */
    val finished: Boolean get() = complete && (advanced || phase.gate == null)
    val startedOn: LocalDate? get() = weeks.mapNotNull { it.firstDate }.minOrNull()

    /** Runs logged against this phase. Skipped slots are not runs. */
    val runs: Int
        get() = weeks.sumOf { w -> w.slots.count { it.link != null && it.link.status != LinkStatus.SKIPPED } }

    /** Sessions completed as written, which is what a session-completed criterion wants. */
    val completedSessions: Set<String>
        get() = weeks.flatMap { w -> w.slots.filter { it.completedInFull }.map { it.session.id } }.toSet()

    val weeksDone: Int get() = weeks.count { it.complete }
}

/** Where the plan has got to. */
sealed interface Position {

    /** Mid-week. The ordinary case. */
    data class InWeek(val week: WeekProgress) : Position

    /**
     * A phase's weeks are all done and nobody has said what happens next.
     *
     * The fold cannot derive this: "missed by 1.8%, advance anyway" and "missed by 6%,
     * repeat three weeks" are both correct readings of the same log. Which one happened is
     * a decision, and it gets written down.
     */
    data class AwaitingDecision(val phase: Phase, val verdict: GateVerdict) : Position

    /** Every phase done and advanced past. */
    data object Finished : Position
}

/**
 * Where you are, computed from the plan and the log.
 *
 * There is no stored cursor anywhere in Steady, and that absence is load-bearing: it is
 * what lets a missed month, a second device and an edited history all work without a sync
 * protocol. Come back after six weeks and you are still on the week you had not finished,
 * because nothing was ever written down that could go stale.
 */
data class PlanState(
    val plan: Plan,
    val card: PaceCard,
    val phases: List<PhaseProgress>,
    val position: Position,
    /** Runs in the folder that are not linked to any slot. A run with a friend. */
    val extras: List<RunEntry>,
    /**
     * This plan's check-up results.
     *
     * Carried here so that judging a gate needs nothing but the state. Passing them in
     * separately was one argument every caller had to remember, and a screen that forgot
     * showed a gate waiting on a test that had already been run.
     */
    val tests: List<TestResult> = emptyList(),
) {
    val currentPhase: PhaseProgress?
        get() = when (position) {
            is Position.InWeek -> phases.firstOrNull { it.phase.id == position.week.occurrence.phase.id }
            is Position.AwaitingDecision -> phases.firstOrNull { it.phase.id == position.phase.id }
            Position.Finished -> null
        }

    val currentWeek: WeekProgress? get() = (position as? Position.InWeek)?.week

    /** What to do next, best first. Empty when the plan is waiting on a decision. */
    val upNext: List<SlotProgress> get() = currentWeek?.remaining ?: emptyList()

    /** Where an ordinary run logged right now would go, or null for an extra. */
    fun nextTarget(): SlotRef? {
        val week = currentWeek ?: return null
        val slot = week.nextRunnable ?: return null
        return SlotRef(week.occurrence.phase.id, week.week.id, slot.session.id)
    }

    /** Where a result for [testId] would go, when this week is waiting for that test. */
    fun testTarget(testId: String): SlotRef? {
        val week = currentWeek ?: return null
        val def = plan.test(testId) ?: return null
        val slot = week.remaining.firstOrNull { it.session.id == def.sessionId } ?: return null
        return SlotRef(week.occurrence.phase.id, week.week.id, slot.session.id)
    }

    /** The check-up the current week is waiting for, with the test that records it. */
    fun pendingTest(): Pair<com.gowthaman.steady.data.TestDef, SlotProgress>? {
        val week = currentWeek ?: return null
        val slot = week.pendingTest ?: return null
        val def = plan.tests.firstOrNull { it.sessionId == slot.session.id } ?: return null
        return def to slot
    }

    val finished: Boolean get() = position is Position.Finished

    /** 1-based, counting extensions, as in "week 8 of a 6-week phase". */
    val weekNumber: Int get() = currentWeek?.occurrence?.number ?: 0

    val phaseNumber: Int get() = currentPhase?.let { plan.displayNumber(it.phase) } ?: 0

    fun phase(id: String): PhaseProgress? = phases.firstOrNull { it.phase.id == id }

    /** The verdict for a phase as things stand, whether or not it has been decided. */
    fun verdict(progress: PhaseProgress): GateVerdict =
        Gates.evaluate(
            plan = plan,
            phase = progress.phase,
            tests = Gates.scope(tests, progress.startedOn),
            completedSessions = progress.completedSessions,
            runsInPhase = progress.runs,
            weeksComplete = progress.complete,
        )

    /** The gate of the phase being run now. [GateVerdict.NoGate] when there is not one. */
    val currentGate: GateVerdict
        get() = currentPhase?.let { verdict(it) } ?: GateVerdict.NoGate
}

object PlanStates {

    /**
     * Folds the log over the plan.
     *
     * Three passes, in this order, and the order is the whole algorithm:
     *
     *  1. Build the queue -- every phase's weeks, plus the weeks an extension re-queued.
     *     Extensions come from events, not from inference, because extending is a decision.
     *  2. Walk the queue in order and consume links. A link names its phase, week and
     *     session explicitly, so matching is by name; walking in order only decides which
     *     *occurrence* of a repeated week a given run belongs to -- the earliest unconsumed
     *     one. That is what makes a repeated week countable at all.
     *  3. Find the position: the first week that is not complete. If a phase's weeks are all
     *     complete, an advance event moves past it and the absence of one stops here with a
     *     verdict to decide.
     *
     * The second pass runs over the whole queue rather than stopping at the current week, so
     * a run logged ahead of where you are still shows up where it belongs.
     */
    fun of(plan: Plan, log: Log): PlanState {
        val scoped = log.forPlan(plan.id)
        val card = PaceCards.of(plan, scoped.tests)

        // --- 1. the queue, and the events that shaped it ---

        val extendCounts = scoped.events
            .filter { it.kind == EventKind.EXTEND }
            .groupingBy { it.phaseId }
            .eachCount()
        val advanced = scoped.events.filter { it.kind == EventKind.ADVANCE }.map { it.phaseId }.toSet()

        // --- 2. consume links into slots ---

        val pool = HashMap<String, ArrayDeque<SlotLink>>()
        scoped.links
            .sortedWith(compareBy({ it.date }, { it.loggedAt }))
            .forEach { pool.getOrPut(key(it.phaseId, it.weekId, it.sessionId)) { ArrayDeque() }.addLast(it) }

        val runs = log.runsById

        val phases = plan.phases.map { phase ->
            val occurrences = queueFor(phase, extendCounts[phase.id] ?: 0)
            val weeks = occurrences.map { occ ->
                WeekProgress(
                    occurrence = occ,
                    slots = occ.week.slots.map { slot ->
                        val session = plan.session(slot.session)
                        val link = pool[key(phase.id, occ.week.id, slot.session)]?.removeFirstOrNull()
                        SlotProgress(
                            slot = slot,
                            // A plan that got this far has been validated, so a missing
                            // session cannot happen; a placeholder beats a crash if it does.
                            session = session ?: missingSession(slot.session),
                            link = link,
                            run = link?.runId?.let { runs[it] },
                        )
                    },
                )
            }
            PhaseProgress(
                phase = phase,
                weeks = weeks,
                extensionsUsed = extendCounts[phase.id] ?: 0,
                advanced = phase.id in advanced,
            )
        }

        // --- 3. the position ---

        var position: Position = Position.Finished
        outer@ for (progress in phases) {
            val incomplete = progress.weeks.firstOrNull { !it.complete }
            if (incomplete != null) {
                position = Position.InWeek(incomplete)
                break@outer
            }
            // A phase with no gate decides nothing, so it advances itself. Phase 0
            // measures; stopping to ask about it would be asking about nothing.
            if (progress.phase.gate != null && !progress.advanced) {
                position = Position.AwaitingDecision(
                    progress.phase,
                    Gates.evaluate(
                        plan = plan,
                        phase = progress.phase,
                        tests = Gates.scope(scoped.tests, progress.startedOn),
                        completedSessions = progress.completedSessions,
                        runsInPhase = progress.runs,
                        weeksComplete = true,
                    ),
                )
                break@outer
            }
        }

        val linkedRunIds = scoped.links.mapNotNull { it.runId.takeIf { id -> id.isNotBlank() } }.toSet()
        val extras = log.runs.filter { it.id !in linkedRunIds }

        return PlanState(plan, card, phases, position, extras, scoped.tests)
    }

    /**
     * A phase's weeks, plus one copy of the gate's repeat weeks per extension taken.
     *
     * Which weeks repeat is the plan's business, not ours -- in the sub-6 plan it is the
     * reset week and the two after it, so an extension is three weeks that end in another
     * test rather than three more weeks of building.
     */
    private fun queueFor(phase: Phase, extensions: Int): List<WeekOccurrence> {
        val out = ArrayList<WeekOccurrence>(phase.weeks.size + extensions * 3)
        phase.weeks.forEach { out.add(WeekOccurrence(phase, it, 1, out.size + 1)) }
        val repeats = phase.gate?.onMiss?.repeatWeeks.orEmpty().mapNotNull { phase.week(it) }
        repeat(extensions) { pass ->
            repeats.forEach { out.add(WeekOccurrence(phase, it, pass + 2, out.size + 1)) }
        }
        return out
    }

    private fun key(phaseId: String, weekId: String, sessionId: String) = "$phaseId/$weekId/$sessionId"

    private fun missingSession(id: String) = SessionDef(
        id = id,
        title = id,
        kind = SessionKind.EASY,
        steps = listOf(Step(kind = StepKind.FREE)),
    )
}
