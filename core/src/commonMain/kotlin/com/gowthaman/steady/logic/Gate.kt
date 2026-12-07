package com.gowthaman.steady.logic

import com.gowthaman.steady.data.Criterion
import com.gowthaman.steady.data.MinSessionsCriterion
import com.gowthaman.steady.data.Phase
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.SessionCriterion
import com.gowthaman.steady.data.TestCriterion
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.data.fmt
import kotlinx.datetime.LocalDate

/** One criterion, judged. */
data class CriterionResult(
    val criterion: Criterion,
    val outcome: Outcome,
    /** How it reads on screen: "5 km under 36:30 - you ran 36:52, 1.0% over". */
    val detail: String,
    /** Percent over the limit, for a time criterion that was missed. */
    val overByPct: Double? = null,
) {
    enum class Outcome { MET, WITHIN_TOLERANCE, MISSED, NOT_YET }

    val label: String get() = criterion.label ?: detail
}

/**
 * The decision at the end of a phase.
 *
 * Four outcomes rather than two, because "missed" and "not measured yet" are completely
 * different situations and conflating them is how a plan ends up telling somebody they
 * failed a test they have not taken.
 */
sealed interface GateVerdict {

    val results: List<CriterionResult>

    /** The phase has no gate. Phase 0 measures; it does not test. */
    data object NoGate : GateVerdict {
        override val results: List<CriterionResult> get() = emptyList()
    }

    data class Pass(override val results: List<CriterionResult>) : GateVerdict

    /**
     * A time criterion missed by less than the gate's tolerance.
     *
     * Two per cent of a 36-minute 5K is 44 seconds, which is a warm day and a bad night's
     * sleep. Treating that as a failure and repeating three weeks is the single most common
     * way a self-coached runner wastes a month.
     */
    data class PassWithinTolerance(
        override val results: List<CriterionResult>,
        val byPct: Double,
    ) : GateVerdict

    data class Miss(
        override val results: List<CriterionResult>,
        val byPct: Double?,
    ) : GateVerdict

    /**
     * Not decidable yet: the test has not been run, or the phase has not had the volume.
     *
     * The second half is the early-pass rule. Hitting the time in week four is
     * [NotReady], not [Pass], until the phase's runs are in -- because a test passed on nine
     * runs means you tested fresh, not that you built anything.
     */
    data class NotReady(
        override val results: List<CriterionResult>,
        val missing: List<String>,
    ) : GateVerdict

    val passed: Boolean get() = this is Pass || this is PassWithinTolerance || this is NoGate
}

object Gates {

    /**
     * Judges a phase's gate.
     *
     * [tests] should already be scoped to the phase -- results from before it started say
     * nothing about it. [PlanState] does that scoping, since it is the thing that knows when
     * the phase began.
     */
    fun evaluate(
        plan: Plan,
        phase: Phase,
        tests: List<TestResult>,
        completedSessions: Set<String>,
        runsInPhase: Int,
        weeksComplete: Boolean,
    ): GateVerdict {
        val gate = phase.gate ?: return GateVerdict.NoGate

        val results = gate.criteria.map { c ->
            when (c) {
                is TestCriterion -> judgeTest(plan, c, tests, gate.tolerancePct)
                is SessionCriterion -> judgeSession(plan, c, completedSessions, weeksComplete)
                is MinSessionsCriterion -> judgeVolume(c, runsInPhase)
            }
        }

        val notYet = results.filter { it.outcome == CriterionResult.Outcome.NOT_YET }
        if (notYet.isNotEmpty()) {
            return GateVerdict.NotReady(results, notYet.map { it.detail })
        }

        val missed = results.filter { it.outcome == CriterionResult.Outcome.MISSED }
        if (missed.isNotEmpty()) {
            return GateVerdict.Miss(results, missed.mapNotNull { it.overByPct }.maxOrNull())
        }

        val close = results.filter { it.outcome == CriterionResult.Outcome.WITHIN_TOLERANCE }
        if (close.isNotEmpty()) {
            return GateVerdict.PassWithinTolerance(
                results,
                close.mapNotNull { it.overByPct }.maxOrNull() ?: 0.0,
            )
        }

        return GateVerdict.Pass(results)
    }

    private fun judgeTest(
        plan: Plan,
        c: TestCriterion,
        tests: List<TestResult>,
        tolerancePct: Double,
    ): CriterionResult {
        val def = plan.test(c.test)
        val name = def?.name ?: c.test
        val best = tests.filter { it.testId == c.test && it.valid && it.durationSec > 0 }
            .minByOrNull { it.durationSec }

        if (best == null) {
            return CriterionResult(
                criterion = c,
                outcome = CriterionResult.Outcome.NOT_YET,
                detail = "$name not run yet (needs ${formatTime(c.maxSec)} or better)",
            )
        }

        if (best.durationSec <= c.maxSec) {
            return CriterionResult(
                criterion = c,
                outcome = CriterionResult.Outcome.MET,
                detail = "$name ${formatTime(best.durationSec)}, inside ${formatTime(c.maxSec)}",
            )
        }

        val overPct = (best.durationSec - c.maxSec) * 100.0 / c.maxSec
        val within = overPct <= tolerancePct
        return CriterionResult(
            criterion = c,
            outcome = if (within) CriterionResult.Outcome.WITHIN_TOLERANCE
            else CriterionResult.Outcome.MISSED,
            detail = "$name ${formatTime(best.durationSec)} against ${formatTime(c.maxSec)}, " +
                "${overPct.fmt(1)}% over",
            overByPct = overPct,
        )
    }

    private fun judgeSession(
        plan: Plan,
        c: SessionCriterion,
        completedSessions: Set<String>,
        weeksComplete: Boolean,
    ): CriterionResult {
        val title = plan.session(c.session)?.title ?: c.session
        return when {
            c.session in completedSessions -> CriterionResult(
                criterion = c,
                outcome = CriterionResult.Outcome.MET,
                detail = "$title completed",
            )
            // Cut short counts as a run and as progress through the week, but not as a
            // capability: that distinction is the whole reason the status column exists.
            !weeksComplete -> CriterionResult(
                criterion = c,
                outcome = CriterionResult.Outcome.NOT_YET,
                detail = "$title not completed yet",
            )
            else -> CriterionResult(
                criterion = c,
                outcome = CriterionResult.Outcome.MISSED,
                detail = "$title was never completed in full",
            )
        }
    }

    private fun judgeVolume(c: MinSessionsCriterion, runsInPhase: Int): CriterionResult = when {
        runsInPhase >= c.count -> CriterionResult(
            criterion = c,
            outcome = CriterionResult.Outcome.MET,
            detail = "$runsInPhase runs in the phase, at least ${c.count} wanted",
        )
        else -> {
            val short = c.count - runsInPhase
            CriterionResult(
                criterion = c,
                outcome = CriterionResult.Outcome.NOT_YET,
                detail = "$short more run${if (short == 1) "" else "s"} before the test means " +
                    "anything ($runsInPhase of ${c.count})",
            )
        }
    }

    /**
     * What the plan says to do about a miss, as a sentence.
     *
     * Reads the phase's own `onMiss` rather than inventing policy, and refuses to offer a
     * third extension: two blocks without the expected gain is a message about recovery,
     * sleep or easy-run discipline, not a programming problem.
     */
    fun adviceOnMiss(phase: Phase, extensionsUsed: Int): String {
        val miss = phase.gate?.onMiss ?: return "No instruction for a miss. Repeat the last three weeks and test again."
        if (extensionsUsed >= miss.maxExtensions) {
            return miss.onExhausted?.message
                ?: "Extensions for this phase are used up. Stop adding and look at recovery, sleep and whether the easy runs are actually easy."
        }
        val weeks = miss.repeatWeeks
        val which = if (weeks.isEmpty()) "the last three weeks"
        else "week" + (if (weeks.size > 1) "s " else " ") + weeks.joinToString(", ")
        val left = miss.maxExtensions - extensionsUsed
        return "Repeat $which and test again. $left extension${if (left == 1) "" else "s"} left."
    }

    /** True when the phase has already been extended as far as the plan allows. */
    fun extensionsExhausted(phase: Phase, extensionsUsed: Int): Boolean {
        val max = phase.gate?.onMiss?.maxExtensions ?: 0
        return extensionsUsed >= max
    }

    /** The window a phase's results are judged in: nothing logged before it started counts. */
    fun scope(tests: List<TestResult>, from: LocalDate?): List<TestResult> =
        if (from == null) emptyList() else tests.filter { it.date >= from }
}
