package com.gowthaman.steady.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.unit.dp
import com.gowthaman.steady.AppModel
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.fmt
import com.gowthaman.steady.data.formatTime
import com.gowthaman.steady.data.parseDistanceKm
import com.gowthaman.steady.data.parseTime

/**
 * Logging a run: two numbers, how it felt, and nothing else.
 *
 * Pace is computed rather than entered -- there is no reason to ask for a number that is
 * already implied by the two above it, and asking invites a third version of the truth.
 *
 * A dialog rather than a sheet because this is a form with a decision at the end, and the
 * one thing it must not do is lose what was typed to a stray swipe.
 */
@Composable
fun LogDialog(
    title: String,
    suggestedKm: Double?,
    suggestedSeconds: Int? = null,
    startPartial: Boolean = false,
    note: String? = null,
    onDismiss: () -> Unit,
    onConfirm: (km: Double, seconds: Int, felt: Int, partial: Boolean) -> Unit,
    onSkip: (() -> Unit)? = null,
) {
    var distance by remember { mutableStateOf(suggestedKm?.let { it.fmt(2) } ?: "") }
    var time by remember { mutableStateOf(suggestedSeconds?.let { formatTime(it) } ?: "") }
    var felt by remember { mutableStateOf(0) }
    // Starts ticked when the session was ended early, because the dialog says so and a
    // form that contradicts its own explanation is worse than one that asks twice.
    var partial by remember { mutableStateOf(startPartial) }

    val km = parseDistanceKm(distance)
    val seconds = parseTime(time)
    val pace = if (km != null && seconds != null && km > 0) (seconds / km).toInt() else null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                note?.let {
                    Note(it)
                    Spacer(Modifier.height(10.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = distance,
                        onValueChange = { distance = it },
                        label = { Text("Distance") },
                        placeholder = { Text("7.2km") },
                        singleLine = true,
                        isError = distance.isNotBlank() && km == null,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Decimal,
                            imeAction = ImeAction.Next,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedTextField(
                        value = time,
                        onValueChange = { time = it },
                        label = { Text("Time") },
                        placeholder = { Text("52:30") },
                        singleLine = true,
                        isError = time.isNotBlank() && seconds == null,
                        // Text, not Number: the numeric keypad has no colon on it, so a
                        // field whose placeholder says 52:30 could not be filled in as
                        // written. Found on a device, which is the only place it shows.
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Text,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.weight(1f),
                    )
                }
                Spacer(Modifier.height(6.dp))
                Note(
                    pace?.let { "That is ${formatTime(it)} per kilometre." }
                        ?: "Kilometres, or add m / mi. Time as mm:ss.",
                )

                Spacer(Modifier.height(14.dp))
                Text("How did it go?", style = MaterialTheme.typography.labelLarge)
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    (1..5).forEach { n ->
                        FilterChip(
                            selected = felt == n,
                            onClick = { felt = if (felt == n) 0 else n },
                            label = { Text(n.toString()) },
                        )
                    }
                }
                Note("1 easy, 5 as hard as it gets. Optional.")

                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = partial, onCheckedChange = { partial = it })
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text("Cut it short", style = MaterialTheme.typography.bodyMedium)
                        Note("Still a run and still progress. Does not satisfy a gate that asks for the session in full.")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { if (km != null && seconds != null) onConfirm(km, seconds, felt, partial) },
                enabled = km != null && seconds != null,
            ) { Text("Log it") }
        },
        dismissButton = {
            Row {
                if (onSkip != null) {
                    TextButton(onClick = onSkip) { Text("Skip it") }
                }
                TextButton(onClick = onDismiss) { Text("Cancel") }
            }
        },
    )
}

/**
 * Recording a check-up, which re-prices every pace in the plan.
 *
 * The "did not count" switch is the whole reason this is not just a run with a label. A
 * check-up run in 34 degrees or with a chest infection is a real thing that happened and a
 * terrible thing to price six weeks of training from.
 */
@Composable
fun TestDialog(
    name: String,
    distanceM: Int,
    onDismiss: () -> Unit,
    onConfirm: (seconds: Int, valid: Boolean) -> Unit,
) {
    var time by remember { mutableStateOf("") }
    var invalid by remember { mutableStateOf(false) }

    val seconds = parseTime(time)
    val pace = seconds?.let { it * 1000 / distanceM }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(name, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                OutlinedTextField(
                    value = time,
                    onValueChange = { time = it },
                    label = { Text("Time") },
                    placeholder = { Text("36:52") },
                    singleLine = true,
                    isError = time.isNotBlank() && seconds == null,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Text,
                        imeAction = ImeAction.Done,
                    ),
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(6.dp))
                Note(
                    pace?.let { "That is ${formatTime(it)} per kilometre. Every pace in the plan moves with it." }
                        ?: "mm:ss, or h:mm:ss for anything past an hour.",
                )
                Spacer(Modifier.height(14.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = invalid, onCheckedChange = { invalid = it })
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text("Do not count this one", style = MaterialTheme.typography.bodyMedium)
                        Note("Kept in your history, kept out of the pace card. For the heat, the wrong route, or a chest infection.")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { seconds?.let { onConfirm(it, !invalid) } },
                enabled = seconds != null,
            ) { Text("Record it") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/** Are you sure, with the consequence spelled out rather than implied. */
@Composable
fun ConfirmDialog(
    title: String,
    body: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title, style = MaterialTheme.typography.titleMedium) },
        text = { Text(body, style = MaterialTheme.typography.bodyMedium) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(confirm) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

/**
 * A plan file somebody opened from outside the app.
 *
 * Opening a file is "look at this", not "replace what I am doing", so this says what the
 * file turned out to be and then asks. The distinction that matters is the second button:
 * adding a plan and running it are two different decisions, and somebody halfway through a
 * phase who taps a plan a friend sent should not come back to find their own one swapped
 * out.
 *
 * A file that is not a plan gets the validator's own reasons rather than "could not open
 * it". They are the only thing that tells whoever wrote the file what to fix.
 */
@Composable
fun OfferedPlanDialog(
    offer: AppModel.Offered,
    /** The plan already in the folder under this id, if there is one. */
    existing: Plan?,
    hasFolder: Boolean,
    onDismiss: () -> Unit,
    onAccept: (use: Boolean) -> Unit,
    onChooseFolder: () -> Unit,
) {
    val plan = offer.plan

    if (plan == null) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text("That file is not a plan", style = MaterialTheme.typography.titleMedium) },
            text = {
                Column {
                    Note("Nothing has been changed. What the file says:")
                    Spacer(Modifier.height(8.dp))
                    offer.problems.take(6).forEach {
                        Text(
                            "- $it",
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.padding(bottom = 2.dp),
                        )
                    }
                }
            },
            confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
        )
        return
    }

    if (!hasFolder) {
        AlertDialog(
            onDismissRequest = onDismiss,
            title = { Text(plan.name, style = MaterialTheme.typography.titleMedium) },
            text = {
                Note(
                    "Steady keeps training in a folder you choose, and does not have one " +
                        "yet. Pick one and open this file again.",
                )
            },
            confirmButton = { TextButton(onClick = onChooseFolder) { Text("Choose a folder") } },
            dismissButton = { TextButton(onClick = onDismiss) { Text("Not now") } },
        )
        return
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(plan.name, style = MaterialTheme.typography.titleMedium) },
        text = {
            Column {
                Text(plan.goal.statement, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(10.dp))
                Line("Phases", "${plan.trainingPhases.size}")
                Line("Weeks", "${plan.phases.sumOf { it.weeks.size }}")
                Line("Sessions", "${plan.sessions.size}")
                Spacer(Modifier.height(10.dp))
                Note(
                    if (existing != null) {
                        "You already have a plan with this name. Adding it replaces the " +
                            "file; every run and check-up you have logged against it stays."
                    } else {
                        "Adding it copies the file into your folder. Nothing is downloaded " +
                            "and nothing is sent anywhere."
                    },
                )
            }
        },
        confirmButton = { TextButton(onClick = { onAccept(true) }) { Text("Add and run it") } },
        dismissButton = {
            Row {
                TextButton(onClick = onDismiss) { Text("Cancel") }
                Spacer(Modifier.width(4.dp))
                TextButton(onClick = { onAccept(false) }) { Text("Just add it") }
            }
        },
    )
}
