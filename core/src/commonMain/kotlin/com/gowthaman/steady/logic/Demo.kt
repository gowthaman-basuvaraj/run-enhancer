package com.gowthaman.steady.logic

import com.gowthaman.steady.data.EventKind
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.PlanEvent
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.SlotLink
import com.gowthaman.steady.data.TestCriterion
import com.gowthaman.steady.data.TestDef
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.Units
import kotlin.random.Random
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.plus

/**
 * A plausible training history, invented.
 *
 * For looking at a dashboard before you have six months of real data, for screenshots, and
 * for testing a plan you have just written -- "run" it and see whether the gates are
 * reachable, whether a phase can actually pass, how long it takes.
 *
 * It is not random data. It drives the real engine: every day it folds the log it has built
 * so far, asks [PlanState] what is next, and logs that. Which means it exercises the week
 * queue, the gate, the extensions and the pace card in exactly the order a person would --
 * and a plan whose gates cannot be met makes the simulation extend forever, which is
 * information worth having before you spend six months finding out.
 *
 * Check-up times come from the plan's own `outcome.expectedTestSec`, so the history agrees
 * with what the plan predicted rather than with a model invented here. [Effort] decides
 * where in that range the runner lands.
 */
object Demo {

    enum class Effort(val label: String) {
        /** Hits the fast end of every prediction. Does every optional run. */
        STRONG("strong"),

        /** Lands on the plan's prediction. Does most optional runs. Passes first time. */
        GOOD("good"),

        /** Misses the first attempt at most gates, skips sessions, extends phases. */
        PATCHY("patchy"),
        ;

        companion object {
            fun from(raw: String?): Effort =
                entries.firstOrNull { it.label.equals(raw?.trim(), ignoreCase = true) } ?: GOOD
        }
    }

    data class Result(val log: Log, val days: Int, val stoppedEarly: String?)

    /**
     * Builds a history for [plan], starting on [from] and stopping after [weeks].
     *
     * Returns everything to be written, as a [Log]. Nothing is written here: the caller
     * decides whether it is going into a folder or into a test.
     */
    fun history(
        plan: Plan,
        from: LocalDate,
        weeks: Int = 26,
        effort: Effort = Effort.GOOD,
        seed: Int = 1,
    ): Result {
        val random = Random(seed)
        val runs = ArrayList<RunEntry>()
        val links = ArrayList<SlotLink>()
        val tests = ArrayList<TestResult>()
        val events = ArrayList<PlanEvent>()
        fun log() = Log(runs, links, tests, events)

        // The sessions that a benchmark is measured inside, so logging one also records it.
        val benchmarkBySession: Map<String, TestDef> = plan.tests
            .filter { it.kind == com.gowthaman.steady.data.TestKind.BENCHMARK }
            .associateBy { it.sessionId }

        var date = from
        val lastDay = from.plus(weeks * 7, DateTimeUnit.DAY)
        var stamp = 1_700_000_000_000L
        var guard = 0
        var stoppedEarly: String? = null

        while (date <= lastDay) {
            if (guard++ > MAX_STEPS) {
                stoppedEarly = "gave up after $MAX_STEPS steps; a gate in this plan may be unreachable"
                break
            }
            val state = PlanStates.of(plan, log())

            when (val position = state.position) {
                is Position.Finished -> {
                    stoppedEarly = null
                    break
                }

                is Position.AwaitingDecision -> {
                    val progress = state.phase(position.phase.id)!!
                    val exhausted = Gates.extensionsExhausted(progress.phase, progress.extensionsUsed)
                    val advance = position.verdict.passed || exhausted
                    events.add(
                        PlanEvent(
                            id = id(random),
                            date = date,
                            planId = plan.id,
                            phaseId = position.phase.id,
                            kind = if (advance) EventKind.ADVANCE else EventKind.EXTEND,
                            detail = if (advance) "passed" else "repeating",
                            loggedAt = stamp++,
                        )
                    )
                    date = date.plus(1, DateTimeUnit.DAY)
                }

                is Position.InWeek -> {
                    val week = position.week
                    val phase = week.occurrence.phase
                    val slot = pick(week, effort, random) ?: run {
                        date = date.plus(1, DateTimeUnit.DAY)
                        continue
                    }

                    // A required session nobody got to. Only the patchy runner does this,
                    // and it is worth doing because a skipped slot completes a week without
                    // counting as a run -- which is exactly what the volume criterion on a
                    // gate is there to catch.
                    if (effort == Effort.PATCHY && !slot.slot.optional && random.nextInt(100) < 6) {
                        links.add(
                            SlotLink(
                                id = id(random),
                                date = date,
                                runId = "",
                                planId = plan.id,
                                phaseId = phase.id,
                                weekId = week.week.id,
                                sessionId = slot.session.id,
                                status = LinkStatus.SKIPPED,
                                notes = "away this week",
                                loggedAt = stamp++,
                            )
                        )
                        date = date.plus(2, DateTimeUnit.DAY)
                        continue
                    }

                    val card = state.card
                    val timeline = SessionTimelines.of(slot.session, card)
                    val isTest = slot.session.kind == SessionKind.TEST
                    val testDef = plan.tests.firstOrNull { it.sessionId == slot.session.id }

                    if (isTest && testDef != null) {
                        val seconds = testTime(plan, phase.id, testDef, tests, effort, random)
                        tests.add(
                            TestResult(
                                id = id(random),
                                date = date,
                                planId = plan.id,
                                testId = testDef.id,
                                distanceM = testDef.distanceM,
                                durationSec = seconds,
                                valid = true,
                                notes = "",
                                loggedAt = stamp++,
                            )
                        )
                        val run = RunEntry(
                            id = id(random),
                            date = date,
                            activity = Units.RUN,
                            durationSec = seconds,
                            distance = testDef.distanceM / 1000.0,
                            distUnit = Units.KM,
                            notes = testDef.name,
                            loggedAt = stamp++,
                        )
                        runs.add(run)
                        links.add(link(id(random), date, run.id, plan.id, phase.id, week.week.id, slot.session.id, LinkStatus.DONE, 4, stamp++))
                        date = date.plus(3, DateTimeUnit.DAY)
                        continue
                    }

                    // An ordinary session: the timeline says how long and how far, plus the
                    // few per cent of noise any real run has in it.
                    val wobble = 1.0 + (random.nextInt(-40, 41) / 1000.0)
                    val duration = (timeline.totalSec * wobble).toInt().coerceAtLeast(60)
                    val metres = (timeline.distanceM(card) * wobble).toInt().coerceAtLeast(100)

                    // Patchy means sometimes cutting one short, which is exactly the case a
                    // capability gate is meant to catch.
                    val cutShort = effort == Effort.PATCHY &&
                        !slot.slot.optional &&
                        random.nextInt(100) < 12
                    val status = if (cutShort) LinkStatus.PARTIAL else LinkStatus.DONE

                    val run = RunEntry(
                        id = id(random),
                        date = date,
                        activity = Units.RUN,
                        durationSec = if (cutShort) (duration * 0.75).toInt() else duration,
                        distance = (if (cutShort) metres * 0.75 else metres.toDouble()) / 1000.0,
                        distUnit = Units.KM,
                        notes = "",
                        loggedAt = stamp++,
                    )
                    runs.add(run)
                    links.add(
                        link(
                            id(random), date, run.id, plan.id, phase.id, week.week.id,
                            slot.session.id, status,
                            felt = when (effort) {
                                Effort.STRONG -> random.nextInt(2, 4)
                                Effort.GOOD -> random.nextInt(2, 5)
                                Effort.PATCHY -> random.nextInt(3, 6)
                            },
                            loggedAt = stamp++,
                        )
                    )

                    // A benchmark is measured inside an ordinary session, so logging the
                    // session is also when its result appears.
                    benchmarkBySession[slot.session.id]?.let { bench ->
                        if (status == LinkStatus.DONE) {
                            tests.add(
                                TestResult(
                                    id = id(random),
                                    date = date,
                                    planId = plan.id,
                                    testId = bench.id,
                                    distanceM = bench.distanceM,
                                    durationSec = benchmarkTime(plan, phase.id, bench, effort, random),
                                    valid = true,
                                    loggedAt = stamp++,
                                )
                            )
                        }
                    }

                    date = date.plus(if (random.nextInt(100) < 70) 3 else 2, DateTimeUnit.DAY)
                }
            }
        }

        return Result(log(), from.daysUntilInclusive(date), stoppedEarly)
    }

    /**
     * Which slot the invented runner does next.
     *
     * The optional third run has to be taken *before* the last required one or it is never
     * taken at all: a week is complete the moment its required slots are, so by the time
     * only the optional is left the fold has already moved on. That is correct behaviour and
     * an easy thing to be surprised by -- the first version of this simulation logged
     * exactly two runs a week for forty weeks and never touched a third.
     */
    private fun pick(week: WeekProgress, effort: Effort, random: Random): SlotProgress? {
        val remaining = week.remaining
        if (remaining.isEmpty()) return null
        val optional = remaining.firstOrNull { it.slot.optional }
        val required = remaining.filter { !it.slot.optional }

        val wantsThree = random.nextInt(100) < when (effort) {
            Effort.STRONG -> 95
            Effort.GOOD -> 55
            Effort.PATCHY -> 20
        }
        return when {
            optional != null && wantsThree && required.size <= 1 -> optional
            required.isNotEmpty() -> required.first()
            else -> optional
        }
    }

    /**
     * Slides the whole history so it ends on [endOn].
     *
     * A dashboard is about the last few months, so an invented history that stops in March
     * is no use in December. The simulation cannot know in advance how many days a plan will
     * take -- that depends on the gates -- so it generates first and shifts afterwards.
     */
    fun Result.endingOn(endOn: LocalDate): Result {
        val last = log.runs.maxOfOrNull { it.date } ?: return this
        val shift = last.daysUntil(endOn)
        if (shift == 0) return this
        fun LocalDate.moved() = plus(shift, DateTimeUnit.DAY)
        return Result(
            log = Log(
                runs = log.runs.map { it.copy(date = it.date.moved()) },
                links = log.links.map { it.copy(date = it.date.moved()) },
                tests = log.tests.map { it.copy(date = it.date.moved()) },
                events = log.events.map { it.copy(date = it.date.moved()) },
            ),
            days = days,
            stoppedEarly = stoppedEarly,
        )
    }

    /**
     * What the runner does in a check-up.
     *
     * From the phase's own `outcome.expectedTestSec` where there is one, so the invented
     * history agrees with what the plan predicted. A patchy runner misses the first attempt
     * and lands on the prediction at the retest -- which is the extension path, and the part
     * of the engine most worth exercising.
     */
    private fun testTime(
        plan: Plan,
        phaseId: String,
        def: TestDef,
        soFar: List<TestResult>,
        effort: Effort,
        random: Random,
    ): Int {
        val phase = plan.phasesById[phaseId]
        val expected = phase?.outcome?.expectedTestSec
        val limit = phase?.gate?.criteria
            ?.filterIsInstance<TestCriterion>()
            ?.firstOrNull { it.test == def.id }
            ?.maxSec

        val fast = expected?.minOrNull() ?: limit ?: 0
        val slow = expected?.maxOrNull() ?: limit ?: 0
        if (fast == 0) return 1800

        val attempts = soFar.count { it.testId == def.id && it.planId == plan.id }
        val attemptedHere = phase?.let { ph ->
            // A retest inside the same phase is the second attempt at this gate.
            soFar.count { it.testId == def.id } - priorPhaseTests(plan, phaseId, soFar)
        } ?: attempts

        val base = when (effort) {
            Effort.STRONG -> fast * 0.98
            Effort.GOOD -> fast.toDouble()
            Effort.PATCHY -> if (attemptedHere <= 0) slow * 1.04 else fast * 1.0
        }
        val noise = random.nextInt(-8, 9)
        return (base.toInt() + noise).coerceAtLeast(600)
    }

    /** Results recorded before this phase started, so "attempts here" can be counted. */
    private fun priorPhaseTests(plan: Plan, phaseId: String, soFar: List<TestResult>): Int {
        val index = plan.phases.indexOfFirst { it.id == phaseId }
        if (index <= 0) return 0
        // One anchoring result per earlier phase that has a gate on it.
        return plan.phases.take(index).count { ph ->
            ph.gate?.criteria?.filterIsInstance<TestCriterion>()?.isNotEmpty() == true
        }
    }

    /** A benchmark lands just inside its limit, or just outside it for a patchy runner. */
    private fun benchmarkTime(
        plan: Plan,
        phaseId: String,
        def: TestDef,
        effort: Effort,
        random: Random,
    ): Int {
        val limit = plan.phasesById[phaseId]?.gate?.criteria
            ?.filterIsInstance<TestCriterion>()
            ?.firstOrNull { it.test == def.id }
            ?.maxSec
            ?: (def.distanceM * plan.goal.paceSecPerKm / 1000)
        val factor = when (effort) {
            Effort.STRONG -> 0.97
            Effort.GOOD -> 0.995
            Effort.PATCHY -> 1.0
        }
        return (limit * factor).toInt() + random.nextInt(-3, 4)
    }

    private fun link(
        id: String,
        date: LocalDate,
        runId: String,
        planId: String,
        phaseId: String,
        weekId: String,
        sessionId: String,
        status: LinkStatus,
        felt: Int,
        loggedAt: Long,
    ) = SlotLink(
        id = id,
        date = date,
        runId = runId,
        planId = planId,
        phaseId = phaseId,
        weekId = weekId,
        sessionId = sessionId,
        status = status,
        felt = felt,
        loggedAt = loggedAt,
    )

    /** Deterministic ids, so the same seed produces the same folder twice. */
    private fun id(random: Random): String {
        val hex = "0123456789abcdef"
        return buildString(12) { repeat(12) { append(hex[random.nextInt(16)]) } }
    }

    private const val MAX_STEPS = 4000

    private fun LocalDate.daysUntilInclusive(other: LocalDate): Int = daysUntil(other) + 1
}
