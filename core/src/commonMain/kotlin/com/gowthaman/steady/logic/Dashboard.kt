package com.gowthaman.steady.logic

import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.YearMonth
import com.gowthaman.steady.data.today
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil
import kotlinx.datetime.minus
import kotlinx.datetime.plus

/**
 * How far through the plan the training is.
 *
 * Weeks rather than time: a plan has no dates in it, so "40% through" can only mean weeks
 * completed out of weeks queued, and the denominator grows when a phase is extended. That
 * is the honest version -- an extension really does mean there is more to do.
 */
data class PlanProgress(
    val weeksDone: Int,
    val weeksQueued: Int,
    val phasesDone: Int,
    val phasesTotal: Int,
    val runsLogged: Int,
    val extensions: Int,
) {
    val fraction: Double get() = if (weeksQueued == 0) 0.0 else weeksDone.toDouble() / weeksQueued
    val percent: Int get() = (fraction * 100).toInt()
}

/**
 * Runs in a month against the band the plan asks for.
 *
 * [shortfall] is the only number here with an opinion in it, and the opinion is the
 * user's own: they said 8 to 12 a month, so falling under 8 is worth seeing. It is a
 * count, not a judgement -- nothing changes colour and nothing is withheld.
 */
data class MonthFigures(
    val month: YearMonth,
    val runs: Int,
    val km: Double,
    val minutes: Int,
    val wantedMin: Int,
    val wantedMax: Int,
) {
    val shortfall: Int get() = (wantedMin - runs).coerceAtLeast(0)
    val inBand: Boolean get() = runs in wantedMin..wantedMax
}

/**
 * Where the check-up times are heading, and nothing more than that.
 *
 * A straight line through the valid anchor results, in seconds per kilometre per month,
 * extended to the goal pace. It is arithmetic on numbers the runner produced -- not a
 * fitness model, not a prediction of form -- and it is labelled as such everywhere it is
 * shown, because the moment it reads as a promise it has started lying.
 *
 * Needs three results. Two points through a straight line is not a trend, it is a line.
 */
data class Projection(
    val fromTests: Int,
    val secPerKmPerMonth: Double,
    val currentSecPerKm: Int,
    val goalSecPerKm: Int,
    val monthsToGoal: Double?,
) {
    val improving: Boolean get() = secPerKmPerMonth > 0.0
    val atGoal: Boolean get() = currentSecPerKm <= goalSecPerKm
}

/**
 * Twelve weeks of turning up, counted.
 *
 * Weeks with at least two runs, because two is what the plan calls a complete week. Not a
 * streak: a streak is a thing you break, and the whole product rule is that a missed week
 * is a normal event. A count out of twelve says the same thing without the threat.
 */
data class Consistency(
    val weeksCounted: Int,
    val weeksWithTwoRuns: Int,
    val weeksWithAnyRun: Int,
    val longestGapDays: Int,
)

/** Everything the Progress screen and `steady dashboard` show, computed once. */
data class Dashboard(
    val plan: Plan,
    val card: PaceCard,
    val state: PlanState,
    val progress: PlanProgress,
    val thisMonth: MonthFigures,
    val months: List<Stats.MonthCount>,
    val anchorHistory: List<Stats.TestPoint>,
    val easyPace: List<Stats.PacePoint>,
    val consistency: Consistency,
    val projection: Projection?,
    val longestRunKm: Double,
    val totalKm: Double,
    val gate: GateVerdict,
    /** Including today. A shortfall on the 4th of the month is not news. */
    val daysLeftInMonth: Int,
)

object Dashboards {

    /** The monthly run band the plan asks for, from its phases. 8-12 in the sub-6 plan. */
    fun monthlyBand(plan: Plan): Pair<Int, Int> {
        val perWeek = plan.phases.mapNotNull { it.runsPerWeek }
        val min = perWeek.mapNotNull { it.min }.minOrNull() ?: 2
        val max = perWeek.mapNotNull { it.max }.maxOrNull() ?: 3
        // Four and a bit weeks in a month, rounded the way a person would say it.
        return (min * 4) to (max * 4)
    }

    fun of(
        plan: Plan,
        log: Log,
        state: PlanState = PlanStates.of(plan, log),
        upTo: LocalDate = today(),
        months: Int = 6,
    ): Dashboard {
        val scoped = log.forPlan(plan.id)
        val linkedRunIds = scoped.links.mapNotNull { it.runId.takeIf(String::isNotBlank) }.toSet()
        val planRuns = log.runs.filter { it.id in linkedRunIds }

        val (wantMin, wantMax) = monthlyBand(plan)
        val month = YearMonth.from(upTo)
        val inMonth = log.runs.filter { YearMonth.from(it.date) == month }

        val progress = PlanProgress(
            weeksDone = state.phases.sumOf { it.weeksDone },
            weeksQueued = state.phases.sumOf { it.weeks.size },
            phasesDone = state.phases.count { it.finished },
            phasesTotal = plan.phases.size,
            runsLogged = state.phases.sumOf { it.runs },
            extensions = state.phases.sumOf { it.extensionsUsed },
        )

        val currentPhase = state.currentPhase
        val gate = state.currentGate

        return Dashboard(
            plan = plan,
            card = state.card,
            state = state,
            progress = progress,
            thisMonth = MonthFigures(
                month = month,
                runs = inMonth.size,
                km = inMonth.sumOf { it.distanceKm ?: 0.0 },
                minutes = inMonth.sumOf { it.durationSec } / 60,
                wantedMin = wantMin,
                wantedMax = wantMax,
            ),
            months = Stats.byMonth(log.runs, months, upTo),
            anchorHistory = Stats.history(scoped.tests, plan.anchor.testId),
            easyPace = Stats.easyPaceTrend(plan, log, months, upTo),
            consistency = consistency(log, upTo),
            projection = projection(plan, scoped.tests),
            longestRunKm = planRuns.maxOfOrNull { it.distanceKm ?: 0.0 } ?: 0.0,
            totalKm = planRuns.sumOf { it.distanceKm ?: 0.0 },
            gate = gate,
            daysLeftInMonth = daysLeftInMonth(upTo),
        )
    }

    private fun daysLeftInMonth(day: LocalDate): Int {
        val firstOfNext = LocalDate(day.year, day.monthNumber, 1).plus(1, DateTimeUnit.MONTH)
        return day.daysUntil(firstOfNext)
    }

    /** Weeks with two runs out of the last twelve, plus the longest gap between runs. */
    fun consistency(log: Log, upTo: LocalDate, weeks: Int = 12): Consistency {
        val from = upTo.minus(weeks * 7 - 1, DateTimeUnit.DAY)
        val window = log.runs.filter { it.date >= from && it.date <= upTo }
        val byWeek = window.groupBy { from.daysUntil(it.date) / 7 }

        val dates = window.map { it.date }.distinct().sorted()
        val gap = when {
            dates.isEmpty() -> from.daysUntil(upTo)
            else -> {
                val inner = dates.zipWithNext().maxOfOrNull { (a, b) -> a.daysUntil(b) } ?: 0
                maxOf(inner, dates.last().daysUntil(upTo), from.daysUntil(dates.first()))
            }
        }

        return Consistency(
            weeksCounted = weeks,
            weeksWithTwoRuns = byWeek.count { (_, runs) -> runs.size >= 2 },
            weeksWithAnyRun = byWeek.size,
            longestGapDays = gap,
        )
    }

    /**
     * A straight line through the check-up times, in seconds per kilometre per month.
     *
     * Least squares on (months since the first test, seconds per km). Null below three
     * valid results, and null when the line is flat or going the wrong way -- in both cases
     * there is nothing to say that a number would not overstate.
     */
    fun projection(plan: Plan, tests: List<TestResult>): Projection? {
        val valid = tests
            .filter { it.testId == plan.anchor.testId && it.valid && it.durationSec > 0 }
            .sortedBy { it.date }
        if (valid.size < 3) return null

        val first = valid.first().date
        val xs = valid.map { first.daysUntil(it.date) / 30.44 }
        val ys = valid.map { it.paceSecPerKm.toDouble() }

        val n = xs.size
        val meanX = xs.sum() / n
        val meanY = ys.sum() / n
        val sxx = xs.sumOf { (it - meanX) * (it - meanX) }
        if (sxx == 0.0) return null
        val sxy = xs.indices.sumOf { (xs[it] - meanX) * (ys[it] - meanY) }
        // Negative slope is improvement; report it the way a person reads it.
        val perMonth = -(sxy / sxx)

        val current = valid.last().paceSecPerKm
        val goal = plan.goal.paceSecPerKm
        val remaining = current - goal

        return Projection(
            fromTests = n,
            secPerKmPerMonth = perMonth,
            currentSecPerKm = current,
            goalSecPerKm = goal,
            monthsToGoal = when {
                remaining <= 0 -> 0.0
                perMonth <= 0.0 -> null
                else -> remaining / perMonth
            },
        )
    }
}
