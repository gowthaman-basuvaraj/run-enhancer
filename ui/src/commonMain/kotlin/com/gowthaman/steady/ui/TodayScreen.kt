package com.gowthaman.steady.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gowthaman.steady.AppModel
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.SessionKind
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.logic.Advisor
import com.gowthaman.steady.logic.GateVerdict
import com.gowthaman.steady.logic.Gates
import com.gowthaman.steady.logic.PhaseProgress
import com.gowthaman.steady.logic.PlanState
import com.gowthaman.steady.logic.Position
import com.gowthaman.steady.logic.SessionTimelines
import com.gowthaman.steady.logic.Share
import com.gowthaman.steady.logic.SlotProgress
import com.gowthaman.steady.ui.theme.SteadyTheme

/**
 * The home screen, and ninety per cent of the app's use.
 *
 * One question answered: what do I run next, and at what pace. Everything else on the screen
 * is context for that answer -- where you are in the plan, what the gate still needs, and
 * what the rest of the week holds.
 */
@Composable
fun TodayScreen(
    model: AppModel,
    onStart: (String) -> Unit,
    onSeePlan: () -> Unit,
) {
    val state by model.state.collectAsState()
    val advice by model.advice.collectAsState()
    val share = rememberSharer()
    val planState = state ?: return
    var logging by remember { mutableStateOf<SlotProgress?>(null) }
    var loggingExtra by remember { mutableStateOf(false) }
    var testing by remember { mutableStateOf<String?>(null) }

    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(16.dp),
    ) {
        Header(planState)

        when (val position = planState.position) {
            is Position.Finished -> FinishedCard(planState, onSeePlan)

            is Position.AwaitingDecision -> GateDecision(
                model = model,
                verdict = position.verdict,
                progress = planState.phase(position.phase.id)!!,
            )

            is Position.InWeek -> {
                val week = position.week
                val next = week.nextRunnable
                val pendingTest = planState.pendingTest()

                // Today's answer first, because it is the one that decides the next hour.
                // Everything under it is still what comes next either way.
                advice?.takeIf { it.kind == Advisor.Kind.REST }?.let { rest ->
                    RestCard(rest)
                    Spacer(Modifier.height(12.dp))
                }

                if (pendingTest != null) {
                    CheckUpCard(
                        name = pendingTest.first.name,
                        rules = pendingTest.first.rules,
                        onRecord = { testing = pendingTest.first.id },
                        onStart = { onStart(pendingTest.second.session.id) },
                    )
                    Spacer(Modifier.height(12.dp))
                }

                if (next != null) {
                    NextCard(
                        planState = planState,
                        slot = next,
                        onStart = { onStart(next.session.id) },
                        onLog = { logging = next },
                    )
                }

                Spacer(Modifier.height(16.dp))
                SectionTitle("The rest of this week")
                week.slots.filter { it !== next }.forEach { slot ->
                    WeekRow(
                        slot = slot,
                        onLog = { if (!slot.satisfied) logging = slot },
                        onShare = {
                            val run = slot.run ?: return@WeekRow
                            share(Share.activity(planState.plan, run, slot.link, planState))
                        },
                    )
                }

                Spacer(Modifier.height(4.dp))
                TextButton(onClick = { loggingExtra = true }) {
                    Text("Log a run that is not part of the plan")
                }

                Spacer(Modifier.height(8.dp))
                planState.currentPhase?.let { phase ->
                    GateSummary(planState, phase)
                }
            }
        }

        Spacer(Modifier.height(24.dp))
    }

    logging?.let { slot ->
        LogDialog(
            title = slot.session.title,
            suggestedKm = suggestedKm(planState, slot),
            onDismiss = { logging = null },
            onConfirm = { km, seconds, felt, partial ->
                model.logRun(
                    distanceKm = km,
                    durationSec = seconds,
                    felt = felt,
                    status = if (partial) LinkStatus.PARTIAL else LinkStatus.DONE,
                    target = com.gowthaman.steady.logic.SlotRef(
                        phaseId = planState.currentWeek!!.occurrence.phase.id,
                        weekId = planState.currentWeek!!.week.id,
                        sessionId = slot.session.id,
                    ),
                )
                logging = null
            },
            onSkip = {
                model.skip(slot.session.id)
                logging = null
            },
        )
    }

    if (loggingExtra) {
        LogDialog(
            title = "An extra run",
            suggestedKm = null,
            note = "Counts towards the month and advances nothing. A run with a friend, a " +
                "parkrun, a holiday.",
            onDismiss = { loggingExtra = false },
            onConfirm = { km, seconds, felt, _ ->
                model.logRun(distanceKm = km, durationSec = seconds, felt = felt, asExtra = true)
                loggingExtra = false
            },
        )
    }

    testing?.let { testId ->
        val def = planState.plan.test(testId)
        if (def != null) {
            TestDialog(
                name = def.name,
                distanceM = def.distanceM,
                onDismiss = { testing = null },
                onConfirm = { seconds, valid ->
                    model.logTest(testId = testId, durationSec = seconds, valid = valid)
                    testing = null
                },
            )
        }
    }
}

@Composable
private fun Header(state: PlanState) {
    val phase = state.currentPhase
    Column {
        Text(state.plan.name, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.height(2.dp))
        Note(
            when {
                state.finished -> "Finished. " + state.plan.goal.statement
                phase == null -> state.plan.goal.statement
                else -> {
                    val n = state.plan.displayNumber(phase.phase)
                    val where = if (n == 0) "Phase 0" else "Phase $n of ${state.plan.trainingPhases.size}"
                    val week = state.currentWeek
                    if (week == null) {
                        "$where - ${phase.phase.name}, all weeks done"
                    } else {
                        "$where - ${phase.phase.name}, week ${week.occurrence.number} of " +
                            "${phase.phase.weeks.size}"
                    }
                }
            },
        )
        Spacer(Modifier.height(10.dp))
    }
}

/**
 * A rest day, said once and without ceremony.
 *
 * No countdown, no "you are N days behind", no encouragement. It says why today is a rest
 * day and what is waiting, and then it stops talking. The session underneath is unchanged
 * and still startable -- this is advice, not a lock.
 */
@Composable
private fun RestCard(advice: Advisor.Advice) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(advice.headline, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(6.dp))
            Note(advice.detail)
            advice.readyOn?.let {
                Spacer(Modifier.height(4.dp))
                Note("Due from $it.")
            }
        }
    }
}

/** The next session: what, why, and at what pace. */
@Composable
private fun NextCard(
    planState: PlanState,
    slot: SlotProgress,
    onStart: () -> Unit,
    onLog: () -> Unit,
) {
    val timeline = SessionTimelines.of(slot.session, planState.card)
    val efforts = SteadyTheme.efforts

    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Pill(
                    if (slot.slot.optional) "optional" else "next",
                    if (slot.slot.optional) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(8.dp))
                Note("about ${timeline.totalMin} minutes")
            }
            Spacer(Modifier.height(8.dp))
            Text(slot.session.title, style = MaterialTheme.typography.headlineSmall)
            slot.session.intent?.let {
                Spacer(Modifier.height(6.dp))
                Note(it)
            }
            slot.slot.note?.let {
                Spacer(Modifier.height(6.dp))
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.secondary,
                )
            }

            Spacer(Modifier.height(14.dp))
            timeline.steps.forEachIndexed { index, step ->
                val previous = timeline.steps.getOrNull(index - 1)
                if (step.repIndex != null && step.repIndex != previous?.repIndex) {
                    Note(step.repLabel ?: "", Modifier.padding(top = 6.dp, bottom = 2.dp))
                }
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                    EffortDot(efforts.forEffort(planState.card.zone(step.zoneKey)?.effort))
                    Spacer(Modifier.width(10.dp))
                    Text(
                        measureOf(step),
                        style = com.gowthaman.steady.ui.theme.MonoNumber,
                        modifier = Modifier.width(66.dp),
                    )
                    Column(Modifier.weight(1f)) {
                        Text(step.label, style = MaterialTheme.typography.bodyMedium)
                        step.paceText?.let {
                            Text(
                                "$it /km",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
                step.cue?.let {
                    Note(it, Modifier.padding(start = 76.dp, bottom = 4.dp))
                }
            }

            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onStart, modifier = Modifier.weight(1f)) { Text("Start") }
                OutlinedButton(onClick = onLog, modifier = Modifier.weight(1f)) { Text("Just log it") }
            }
        }
    }
}

private fun measureOf(step: com.gowthaman.steady.logic.TimelineStep): String {
    val seconds = step.durationSec
    val metres = step.distanceM
    val count = step.count
    return when {
        seconds != null -> formatTime(seconds)
        metres != null -> if (metres % 1000 == 0) "${metres / 1000} km" else "$metres m"
        count != null -> "x$count"
        else -> ""
    }
}

@Composable
private fun WeekRow(slot: SlotProgress, onLog: () -> Unit, onShare: () -> Unit) {
    val state = when (slot.link?.status) {
        LinkStatus.DONE -> "done"
        LinkStatus.PARTIAL -> "cut short"
        LinkStatus.SKIPPED -> "skipped"
        null -> if (slot.slot.optional) "optional" else "to do"
    }
    Row(
        Modifier.fillMaxWidth().padding(vertical = 7.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(slot.session.title, style = MaterialTheme.typography.bodyMedium)
            Note(state + (slot.link?.date?.let { " on $it" } ?: ""))
        }
        when {
            !slot.satisfied -> TextButton(onClick = onLog) { Text("Log") }
            // Only a run can be shared. A skipped slot has a row and no run behind it, and
            // there is nothing to tell anybody about a session that did not happen.
            slot.run != null -> TextButton(onClick = onShare) { Text("Share") }
        }
    }
}

@Composable
private fun GateSummary(state: PlanState, phase: PhaseProgress) {
    val verdict = state.currentGate
    SectionTitle("What the gate needs")
    if (verdict is GateVerdict.NoGate) {
        Note("This phase measures; it does not test.")
        return
    }
    verdict.results.forEach { result ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            Text(mark(result.outcome.name), style = com.gowthaman.steady.ui.theme.MonoNumber)
            Spacer(Modifier.width(8.dp))
            Text(result.detail, style = MaterialTheme.typography.bodySmall)
        }
    }
    Spacer(Modifier.height(6.dp))
    Note(phase.phase.outcome.headline)
}

/** The four states a criterion can be in, as four characters that line up. */
private fun mark(outcome: String): String = when (outcome) {
    "MET" -> "[x]"
    "WITHIN_TOLERANCE" -> "[~]"
    "MISSED" -> "[ ]"
    else -> "[.]"
}

/** The one screen that asks a question: the phase is over, what happened? */
@Composable
private fun GateDecision(model: AppModel, verdict: GateVerdict, progress: PhaseProgress) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text(progress.phase.name, style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                when (verdict) {
                    is GateVerdict.Pass -> "Passed."
                    is GateVerdict.PassWithinTolerance ->
                        "Missed by ${verdict.byPct.toInt()}%, which is a warm day and a bad " +
                            "night's sleep rather than a fitness verdict. That counts as a pass."
                    is GateVerdict.Miss -> "Missed" + (verdict.byPct?.let { " by ${it.toInt()}%" } ?: "") + "."
                    is GateVerdict.NotReady -> "Not decidable yet."
                    GateVerdict.NoGate -> "Nothing to decide."
                },
                style = MaterialTheme.typography.bodyLarge,
            )

            Spacer(Modifier.height(10.dp))
            verdict.results.forEach { result ->
                Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
                    Text(mark(result.outcome.name), style = com.gowthaman.steady.ui.theme.MonoNumber)
                    Spacer(Modifier.width(8.dp))
                    Text(result.detail, style = MaterialTheme.typography.bodySmall)
                }
            }

            Spacer(Modifier.height(14.dp))
            when (verdict) {
                is GateVerdict.NotReady -> Note(
                    "Nothing to decide until " + verdict.missing.joinToString("; ") + ".",
                )
                is GateVerdict.Miss -> {
                    Note(Gates.adviceOnMiss(progress.phase, progress.extensionsUsed))
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { model.decide(advance = false) },
                            modifier = Modifier.weight(1f),
                            enabled = !Gates.extensionsExhausted(progress.phase, progress.extensionsUsed),
                        ) { Text("Repeat and retest") }
                        OutlinedButton(
                            onClick = { model.decide(advance = true) },
                            modifier = Modifier.weight(1f),
                        ) { Text("Advance anyway") }
                    }
                }
                else -> {
                    Note(progress.phase.outcome.headline)
                    Spacer(Modifier.height(10.dp))
                    Button(
                        onClick = { model.decide(advance = true) },
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Advance to the next phase") }
                }
            }
        }
    }
}

@Composable
private fun CheckUpCard(
    name: String,
    rules: List<String>,
    onRecord: () -> Unit,
    onStart: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
    ) {
        Column(Modifier.padding(16.dp)) {
            Pill("check-up week", MaterialTheme.colorScheme.onSecondaryContainer)
            Spacer(Modifier.height(8.dp))
            Text(name, style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            rules.forEach {
                Text(
                    "- $it",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.padding(bottom = 3.dp),
                )
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = onStart, modifier = Modifier.weight(1f)) { Text("Start it") }
                OutlinedButton(onClick = onRecord, modifier = Modifier.weight(1f)) {
                    Text("Record a time")
                }
            }
        }
    }
}

@Composable
private fun FinishedCard(state: PlanState, onSeePlan: () -> Unit) {
    Card {
        Column(Modifier.padding(16.dp)) {
            Text("Plan finished", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
            Text(state.plan.goal.statement, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(10.dp))
            Note(
                "A new target is a new plan: a different goal pace needs a different anchor. " +
                    "Import the next one in Settings, and this one stays in the folder as history.",
            )
            Spacer(Modifier.height(12.dp))
            OutlinedButton(onClick = onSeePlan) { Text("Look back over it") }
        }
    }
}

private fun suggestedKm(state: PlanState, slot: SlotProgress): Double? {
    val timeline = SessionTimelines.of(slot.session, state.card)
    val metres = timeline.distanceM(state.card)
    return if (metres > 0 && slot.session.kind != SessionKind.REST) metres / 1000.0 else null
}
