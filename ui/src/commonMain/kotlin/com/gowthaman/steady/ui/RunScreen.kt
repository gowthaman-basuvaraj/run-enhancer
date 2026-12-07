package com.gowthaman.steady.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gowthaman.steady.AppModel
import com.gowthaman.steady.data.LinkStatus
import com.gowthaman.steady.data.StepKind
import com.gowthaman.steady.data.fmt
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.logic.SessionTimelines
import com.gowthaman.steady.logic.Track
import com.gowthaman.steady.logic.Timeline
import com.gowthaman.steady.logic.TimelineStep
import com.gowthaman.steady.ui.theme.SteadyTheme
import kotlinx.coroutines.delay

/**
 * A session, step by step, while the phone is in a pocket.
 *
 * The design constraint is that nobody is looking at it. So the current step is enormous,
 * the pace is on it, a tone and a buzz mark every change, and the two controls that matter
 * -- pause and next -- are big enough to hit through a sleeve without aiming.
 *
 * Distance steps cannot be counted down without GPS, so they are not pretended to be: a
 * 400 m rep shows the distance and its target pace and waits for a tap. That is honest, and
 * it is also how a watch is used in practice.
 */
@Composable
fun RunScreen(
    model: AppModel,
    sessionId: String,
    onDone: () -> Unit,
) {
    val state by model.state.collectAsState()
    val planState = state ?: return
    val session = planState.plan.session(sessionId) ?: return
    val timeline = remember(sessionId, planState.card) {
        SessionTimelines.of(session, planState.card)
    }
    val cues = rememberCues()
    val tracker = rememberTracker()
    val tracking = tracker.state.running

    var index by remember { mutableIntStateOf(0) }
    var elapsedInStep by remember { mutableIntStateOf(0) }
    var totalElapsed by remember { mutableIntStateOf(0) }
    var running by remember { mutableStateOf(true) }
    var finishing by remember { mutableStateOf(false) }
    // Where the current step began, so a measured rep can count itself out.
    var stepStartM by remember { mutableDoubleStateOf(0.0) }

    val step = timeline.steps.getOrNull(index)
    KeepAwake(enabled = true)

    val coveredM = tracker.state.distanceM - stepStartM

    /** Moves on, from the clock, the tap, or the distance having been covered. */
    fun advance() {
        if (index >= timeline.steps.lastIndex) {
            cues.finish()
            finishing = true
            running = false
        } else {
            index += 1
            elapsedInStep = 0
            stepStartM = tracker.state.distanceM
        }
    }

    // A measured step counts itself out when the GPS says it has been covered. Without a
    // fix it waits for the tap instead, which is the honest behaviour: nothing here knows
    // how far you have gone unless something told it.
    val target = step?.distanceM
    if (running && tracking && target != null && tracker.state.hasFix && coveredM >= target) {
        advance()
    }

    // One tick a second, and the timer only advances on a timed step. A distance step waits
    // for the tap, because nothing here knows how far you have gone.
    LaunchedEffect(index, running) {
        val current = timeline.steps.getOrNull(index) ?: return@LaunchedEffect
        cues.step(current.label)
        while (running) {
            delay(1000)
            totalElapsed += 1
            elapsedInStep += 1
            val limit = current.durationSec
            if (limit != null && elapsedInStep >= limit) {
                advance()
                return@LaunchedEffect
            }
        }
    }

    if (step == null || finishing) {
        FinishSheet(
            timeline = timeline,
            card = planState,
            elapsed = totalElapsed,
            // A measured distance beats an estimate, when there was one.
            measuredM = tracker.state.distanceM.takeIf { tracker.state.hasFix && it > 100 },
            completedInFull = step == null || index >= timeline.steps.lastIndex,
            onSave = { km, seconds, felt, partial ->
                model.logRun(
                    distanceKm = km,
                    durationSec = seconds,
                    felt = felt,
                    status = if (partial) LinkStatus.PARTIAL else LinkStatus.DONE,
                )
                onDone()
            },
            onDiscard = onDone,
        )
        return
    }

    val efforts = SteadyTheme.efforts
    val colour = efforts.forEffort(planState.card.zone(step.zoneKey)?.effort)

    Column(
        Modifier.fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .safeDrawingPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(session.title, style = MaterialTheme.typography.titleSmall)
                Note(
                    "step ${index + 1} of ${timeline.steps.size} - " +
                        "${formatTime(totalElapsed)} elapsed" +
                        if (tracking && tracker.state.hasFix) {
                            " - ${(tracker.state.distanceM / 1000).fmt(2)} km"
                        } else {
                            ""
                        },
                )
            }
            if (tracker.state.available) {
                FilterChip(
                    selected = tracking,
                    onClick = { if (tracking) tracker.stop() else tracker.start() },
                    label = { Text("GPS") },
                )
                Spacer(Modifier.width(6.dp))
            }
            TextButton(onClick = { running = false; finishing = true }) { Text("End") }
        }

        // One line, only while it is saying something worth reading.
        val waiting = tracking && !tracker.state.hasFix
        val note = tracker.state.problem ?: if (waiting) "Waiting for a signal." else null
        note?.let {
            Note(it, Modifier.padding(horizontal = 16.dp, vertical = 2.dp))
        }

        Box(
            Modifier.fillMaxWidth().weight(1f).background(colour.copy(alpha = 0.13f)),
            contentAlignment = Alignment.Center,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                step.repLabel?.let {
                    Text(it.uppercase(), style = MaterialTheme.typography.labelSmall, color = colour)
                    Spacer(Modifier.height(6.dp))
                }
                Text(
                    step.label,
                    style = MaterialTheme.typography.headlineMedium,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
                Spacer(Modifier.height(10.dp))

                val limit = step.durationSec
                if (limit != null) {
                    Text(
                        formatTime((limit - elapsedInStep).coerceAtLeast(0)),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 72.sp,
                        color = colour,
                    )
                } else if (tracking && tracker.state.hasFix && target != null) {
                    // Counting down the metres it has actually seen, not the metres it hopes
                    // you have run: the number only moves when a fix was believed.
                    Text(
                        "${(target - coveredM).coerceAtLeast(0.0).toInt()} m",
                        fontFamily = FontFamily.Monospace,
                        fontSize = 72.sp,
                        color = colour,
                    )
                    Spacer(Modifier.height(4.dp))
                    Note("of ${measureLabel(step)} left")
                } else {
                    Text(
                        measureLabel(step),
                        fontFamily = FontFamily.Monospace,
                        fontSize = 56.sp,
                        color = colour,
                    )
                    Spacer(Modifier.height(4.dp))
                    Note(
                        if (tracking) "waiting for a signal; tap Next when you finish it"
                        else "tap Next when you finish it",
                    )
                }

                step.paceText?.let {
                    Spacer(Modifier.height(8.dp))
                    Text("$it per km", style = MaterialTheme.typography.titleMedium, color = colour)
                }

                // Live pace against the target, and nothing when there is no target to be
                // against. Averaged over the last stretch; see Track for why.
                val live = tracker.state.livePaceSecPerKm
                val wanted = step.paceSecPerKm
                if (tracking && live != null) {
                    Spacer(Modifier.height(10.dp))
                    val onTarget = wanted == null || Track.onTarget(live, wanted)
                    Text(
                        "now ${formatTime(live)} /km",
                        style = MaterialTheme.typography.headlineSmall,
                        color = if (onTarget) colour else MaterialTheme.colorScheme.error,
                    )
                    if (wanted != null && !onTarget) {
                        val drift = Track.drift(live, wanted)
                        Note(
                            if (drift > 0) "${drift} seconds a kilometre slow"
                            else "${-drift} seconds a kilometre fast, which is also a miss",
                        )
                    }
                }
                step.cue?.let {
                    Spacer(Modifier.height(12.dp))
                    Text(
                        it,
                        style = MaterialTheme.typography.bodyMedium,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 28.dp),
                    )
                }
            }
        }

        timeline.steps.getOrNull(index + 1)?.let { next ->
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Note("next")
                Spacer(Modifier.width(10.dp))
                Text(
                    measureLabel(next) + "  " + next.label,
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }

        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            OutlinedButton(
                onClick = { running = !running },
                modifier = Modifier.weight(1f).height(56.dp),
            ) { Text(if (running) "Pause" else "Resume") }
            Button(
                onClick = { advance() },
                modifier = Modifier.weight(1f).height(56.dp),
            ) { Text(if (index >= timeline.steps.lastIndex) "Finish" else "Next") }
        }
    }
}

private fun measureLabel(step: TimelineStep): String {
    val seconds = step.durationSec
    val metres = step.distanceM
    return when {
        seconds != null -> formatTime(seconds)
        metres != null -> if (metres % 1000 == 0) "${metres / 1000} km" else "$metres m"
        step.kind == StepKind.PICKUPS -> "${step.count ?: 1} pickups"
        else -> ""
    }
}

/**
 * The end of a session: what it was, and what to write down.
 *
 * Pre-filled from the timeline and the clock, because the app already knows roughly how far
 * and exactly how long -- and a form that is already correct gets logged, while an empty one
 * gets postponed.
 */
@Composable
private fun FinishSheet(
    timeline: Timeline,
    card: com.gowthaman.steady.logic.PlanState,
    elapsed: Int,
    measuredM: Double?,
    completedInFull: Boolean,
    onSave: (km: Double, seconds: Int, felt: Int, partial: Boolean) -> Unit,
    onDiscard: () -> Unit,
) {
    var logging by remember { mutableStateOf(true) }
    val estimated = timeline.distanceM(card.card)
    val metres = measuredM ?: estimated.toDouble()

    if (logging) {
        LogDialog(
            title = timeline.session.title,
            // Pre-filled from the timeline and the clock: the app already knows roughly how
            // far and exactly how long, and a form that is already right gets logged while
            // an empty one gets postponed. Both numbers stay editable -- a watch beats an
            // estimate every time.
            suggestedKm = when {
                measuredM != null -> metres / 1000.0
                completedInFull -> metres / 1000.0
                else -> metres * elapsed / (timeline.totalSec.coerceAtLeast(1) * 1000.0)
            },
            suggestedSeconds = elapsed.takeIf { it > 30 },
            startPartial = !completedInFull,
            note = when {
                measuredM != null && completedInFull ->
                    "The session as written, and the distance is what the GPS measured."
                measuredM != null ->
                    "Ended early, so it is ticked as cut short. The distance is what the GPS " +
                        "measured up to that point."
                completedInFull ->
                    "Checked off as the session as written. The distance is this app's " +
                        "estimate; correct it from your watch if you have one."
                else ->
                    "Ended early, so it is ticked as cut short: still a run, still progress, " +
                        "and not a session the gate can count."
            },
            onDismiss = { logging = false; onDiscard() },
            onConfirm = { km, seconds, felt, partial -> onSave(km, seconds, felt, partial) },
        )
        return
    }

    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Nothing logged", style = MaterialTheme.typography.titleMedium)
            Note("The session ran for ${formatTime(elapsed)}.")
            Spacer(Modifier.height(12.dp))
            Button(onClick = { logging = true }) { Text("Log it after all") }
            Spacer(Modifier.height(6.dp))
            TextButton(onClick = onDiscard) { Text("Back to today") }
        }
    }
}
