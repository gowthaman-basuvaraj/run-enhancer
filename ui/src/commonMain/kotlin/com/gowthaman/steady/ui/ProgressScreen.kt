package com.gowthaman.steady.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gowthaman.steady.AppModel
import com.gowthaman.steady.data.fmt
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.logic.Dashboard
import com.gowthaman.steady.logic.Share

/**
 * Four honest numbers and nothing invented.
 *
 * Check-up times, logged paces, runs per month, and how far through the plan the weeks are.
 * No training-load score, no readiness, no fitness estimate -- every figure here is either
 * something that was done or arithmetic on something that was done, and the one
 * forward-looking line says so out loud.
 */
@Composable
fun ProgressScreen(model: AppModel) {
    val board by model.dashboard.collectAsState()
    val share = rememberSharer()
    val dash = board ?: return

    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        item { ProgressHeader(dash, onShare = { share(Share.progress(dash)) }) }
        item { Spacer(Modifier.height(14.dp)) }
        item { MonthCard(dash) }
        item { Spacer(Modifier.height(14.dp)) }
        item { CheckUpCard(dash) }
        item { Spacer(Modifier.height(14.dp)) }
        item { EasyPaceCard(dash) }
        item { Spacer(Modifier.height(14.dp)) }
        item { TurningUpCard(dash) }
        item { Spacer(Modifier.height(28.dp)) }
    }
}

@Composable
private fun ProgressHeader(dash: Dashboard, onShare: () -> Unit) {
    val p = dash.progress
    Card {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Note("through the plan")
                    BigNumber("${p.percent}", "%")
                }
                Column(horizontalAlignment = Alignment.End) {
                    Note("runs on this plan")
                    BigNumber("${p.runsLogged}")
                }
            }
            Spacer(Modifier.height(10.dp))
            ProgressBar(p.fraction.toFloat(), height = 8)
            Spacer(Modifier.height(8.dp))
            Note(
                "${p.weeksDone} of ${p.weeksQueued} weeks, ${p.phasesDone} phase" +
                    (if (p.phasesDone == 1) "" else "s") + " behind you" +
                    if (p.extensions > 0) {
                        ", ${p.extensions} extension" + (if (p.extensions == 1) "" else "s") + " taken"
                    } else {
                        ""
                    },
            )

            Spacer(Modifier.height(12.dp))
            Line("Total distance", "${dash.totalKm.fmt(0)} km")
            Line("Longest run", "${dash.longestRunKm.fmt(1)} km")
            Line("Pace card anchored on", dash.card.anchoredOn?.toString() ?: "not yet")

            Spacer(Modifier.height(4.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                TextButton(onClick = onShare) { Text("Share progress") }
            }

            dash.projection?.let { pr ->
                Spacer(Modifier.height(12.dp))
                SectionTitle("Rate of improvement")
                if (pr.atGoal) {
                    Text("Already at goal pace.", style = MaterialTheme.typography.bodyMedium)
                } else if (!pr.improving) {
                    Text(
                        "Flat across ${pr.fromTests} check-ups.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Note("Look at recovery, sleep and whether the easy runs are actually easy before adding work.")
                } else {
                    Text(
                        "${pr.secPerKmPerMonth.fmt(1)} seconds per kilometre, per month",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Note(
                        "Across ${pr.fromTests} check-ups. At that rate " +
                            "${formatTime(pr.goalSecPerKm)}/km is about " +
                            "${pr.monthsToGoal?.fmt(1) ?: "?"} months away - arithmetic on your own " +
                            "times, not a promise.",
                    )
                }
            }
        }
    }
}

@Composable
private fun MonthCard(dash: Dashboard) {
    val m = dash.thisMonth
    Card {
        Column(Modifier.padding(16.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Column {
                    Note("runs this month")
                    BigNumber(
                        "${m.runs}",
                        "of ${m.wantedMin}-${m.wantedMax}",
                        if (m.inBand) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.onSurface,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Note("distance")
                    BigNumber(m.km.fmt(0), "km")
                }
            }
            Spacer(Modifier.height(4.dp))
            Note(
                when {
                    m.inBand -> "Inside the band you set."
                    m.shortfall > 0 && dash.daysLeftInMonth > 8 ->
                        "${dash.daysLeftInMonth} days left in the month."
                    m.shortfall > 0 ->
                        "${m.shortfall} short, ${dash.daysLeftInMonth} days left. Twelve a month is a third more training than eight."
                    else -> "Above the band. Keep an eye on how the easy runs feel."
                },
            )

            Spacer(Modifier.height(16.dp))
            MonthBars(
                values = dash.months.map { it.runs },
                labels = dash.months.map { it.month.toString().takeLast(2) },
                bandMin = m.wantedMin,
                bandMax = m.wantedMax,
            )
            Spacer(Modifier.height(6.dp))
            Note("The shaded band is the ${m.wantedMin}-${m.wantedMax} runs a month this plan asks for.")
        }
    }
}

@Composable
private fun CheckUpCard(dash: Dashboard) {
    val history = dash.anchorHistory
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(
                dash.plan.anchorTest?.name ?: "Check-ups",
                style = MaterialTheme.typography.titleMedium,
            )
            Spacer(Modifier.height(4.dp))
            if (history.isEmpty()) {
                Note("No check-up yet. The first one makes every pace in the plan real rather than a guess.")
                return@Column
            }

            Note("The one number the whole plan is priced from. The line is your goal pace.")
            Spacer(Modifier.height(12.dp))
            PaceTrend(
                secPerKm = history.filter { it.result.valid }.map { it.result.paceSecPerKm },
                goalSecPerKm = dash.plan.goal.paceSecPerKm,
            )
            Spacer(Modifier.height(12.dp))
            history.reversed().forEach { point ->
                Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Text(
                        point.result.date.toString(),
                        style = com.gowthaman.steady.ui.theme.MonoNumber,
                        modifier = Modifier.width(96.dp),
                    )
                    Text(
                        formatTime(point.result.durationSec),
                        style = com.gowthaman.steady.ui.theme.MonoNumber,
                        modifier = Modifier.width(72.dp),
                    )
                    Text(
                        point.deltaSec?.let {
                            if (it >= 0) "${formatTime(it)} faster" else "${formatTime(-it)} slower"
                        } ?: if (point.result.valid) "first one" else "did not count",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun EasyPaceCard(dash: Dashboard) {
    if (dash.easyPace.isEmpty()) return
    Card {
        Column(Modifier.padding(16.dp)) {
            Text("Easy pace, by month", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Note("The same breathing covering more ground. The first thing to move, and the best sign the base is growing.")
            Spacer(Modifier.height(12.dp))
            dash.easyPace.reversed().forEach { point ->
                Line("${point.month}  (${point.runs} runs)", "${formatTime(point.secPerKm)} /km")
            }
        }
    }
}

@Composable
private fun TurningUpCard(dash: Dashboard) {
    val c = dash.consistency
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text("Turning up", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(2.dp))
            Note("Not a streak. A missed week is a normal event; this is just the count.")
            Spacer(Modifier.height(10.dp))
            Line("Weeks with two runs", "${c.weeksWithTwoRuns} of ${c.weeksCounted}")
            Line("Weeks with any run", "${c.weeksWithAnyRun} of ${c.weeksCounted}")
            Line("Longest gap", "${c.longestGapDays} days")
        }
    }
}
