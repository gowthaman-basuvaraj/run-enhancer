package com.gowthaman.steady.logic

import com.gowthaman.steady.data.Log
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.RunEntry
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.TestResult
import com.gowthaman.steady.data.YearMonth
import kotlinx.datetime.LocalDate
import kotlinx.datetime.daysUntil

/**
 * The three honest numbers, and nothing else.
 *
 * Test times, logged paces, run counts. No training-load score, no recovery percentage, no
 * fitness estimate -- everything here is something that was done, not something guessed at.
 * The restraint is the product: a number the app invented is a number the user cannot check.
 */
object Stats {

    data class MonthCount(val month: YearMonth, val runs: Int, val km: Double, val minutes: Int)

    /** Runs per month, newest last, with gaps filled in as zeroes so a quiet month shows. */
    fun byMonth(runs: List<RunEntry>, months: Int, upTo: LocalDate): List<MonthCount> {
        val end = YearMonth.from(upTo)
        return (months - 1 downTo 0).map { back ->
            val m = end.minusMonths(back)
            val inMonth = runs.filter { YearMonth.from(it.date) == m }
            MonthCount(
                month = m,
                runs = inMonth.size,
                km = inMonth.sumOf { it.distanceKm ?: 0.0 },
                minutes = inMonth.sumOf { it.durationSec } / 60,
            )
        }
    }

    fun countIn(runs: List<RunEntry>, month: YearMonth): Int =
        runs.count { YearMonth.from(it.date) == month }

    data class TestPoint(
        val result: TestResult,
        /** Seconds faster than the previous valid result of the same test. */
        val deltaSec: Int?,
    )

    /**
     * One test's history, oldest first, with the change between results.
     *
     * Invalid results are kept in the list and excluded from the deltas, because a check-up
     * you ran with a chest infection is part of what happened and no part of the trend.
     */
    fun history(tests: List<TestResult>, testId: String): List<TestPoint> {
        val ordered = tests.filter { it.testId == testId }
            .sortedWith(compareBy({ it.date }, { it.loggedAt }))
        var previousValid: TestResult? = null
        return ordered.map { r ->
            val delta = if (r.valid) previousValid?.let { it.durationSec - r.durationSec } else null
            if (r.valid) previousValid = r
            TestPoint(r, delta)
        }
    }

    data class PacePoint(val month: YearMonth, val secPerKm: Int, val runs: Int)

    /**
     * Average pace of the easy running, by month.
     *
     * The real measure of base fitness, and the one that moves first: the same breathing
     * covering more ground. Only runs linked to an easy or long session count -- an
     * unattached run with a friend and a check-up are both honest runs and neither says
     * anything about easy pace.
     */
    fun easyPaceTrend(plan: Plan, log: Log, months: Int, upTo: LocalDate): List<PacePoint> {
        val easySessions = plan.sessions
            .filter { it.kind == SessionKind.EASY || it.kind == SessionKind.LONG }
            .map { it.id }
            .toSet()
        val runsById = log.runsById
        val easyRuns = log.links
            .filter { it.planId == plan.id && it.sessionId in easySessions }
            .mapNotNull { runsById[it.runId] }
            .filter { it.paceSecPerKm != null }

        val end = YearMonth.from(upTo)
        return (months - 1 downTo 0).mapNotNull { back ->
            val m = end.minusMonths(back)
            val inMonth = easyRuns.filter { YearMonth.from(it.date) == m }
            if (inMonth.isEmpty()) return@mapNotNull null
            PacePoint(
                month = m,
                secPerKm = inMonth.sumOf { it.paceSecPerKm!! } / inMonth.size,
                runs = inMonth.size,
            )
        }
    }

    data class Totals(val runs: Int, val km: Double, val minutes: Int, val longestKm: Double)

    fun totals(runs: List<RunEntry>, from: LocalDate, to: LocalDate): Totals {
        val window = runs.filter { it.date >= from && it.date <= to }
        return Totals(
            runs = window.size,
            km = window.sumOf { it.distanceKm ?: 0.0 },
            minutes = window.sumOf { it.durationSec } / 60,
            longestKm = window.maxOfOrNull { it.distanceKm ?: 0.0 } ?: 0.0,
        )
    }

    /** Days since the last run, or null when nothing has ever been logged. */
    fun daysSinceLastRun(runs: List<RunEntry>, today: LocalDate): Int? {
        val last = runs.maxByOrNull { it.date }?.date ?: return null
        return last.daysUntil(today)
    }
}
