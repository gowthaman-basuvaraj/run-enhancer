package com.gowthaman.steady.ui

import androidx.compose.foundation.clickable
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
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.gowthaman.steady.AppModel
import com.gowthaman.steady.data.CsvFormat
import com.gowthaman.steady.logic.PaceCard
import com.gowthaman.steady.logic.PaceCards
import com.gowthaman.steady.logic.ResolvedZone
import com.gowthaman.steady.ui.theme.SteadyTheme

/**
 * The folder, the plans, and what the app refuses to do.
 *
 * Short on purpose. There are no preferences to speak of -- a plan carries its own paces,
 * its own run-per-week band and its own rules, so the things other apps put in Settings are
 * already in the plan file.
 */
@Composable
fun SettingsScreen(model: AppModel, onPlans: () -> Unit) {
    val folder by model.folder.collectAsState()
    val installed by model.installed.collectAsState()
    val log by model.log.collectAsState()
    val plan by model.plan.collectAsState()
    val cues = rememberCues()
    val share = rememberSharer()
    val pickFolder = rememberFolderPicker { model.useFolder(it) }
    val nudges by model.nudges.collectAsState()
    // Granting is the yes: the switch follows the answer rather than asking twice.
    val permission = rememberNotificationPermission { granted -> model.setNudges(granted) }
    var confirmForget by remember { mutableStateOf(false) }

    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        item {
            Text("Settings", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(16.dp))
        }

        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("Data folder", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Note(folder?.let { readable(it) } ?: "Not chosen")
                    Spacer(Modifier.height(10.dp))
                    Line("Runs in the folder", "${log.runs.size}")
                    Line("Check-ups", "${log.tests.size}")
                    Line("Plans", "${installed.count { it.plan != null }}")
                    Spacer(Modifier.height(10.dp))
                    Note(
                        "Plain files: runs go in ${CsvFormat.CARDIO_PREFIX}YYYY-MM.csv, which is " +
                            "Uncomplicated's own format, and everything Steady adds is in files " +
                            "beginning run-. Point both apps at one folder and each reads what " +
                            "the other wrote.",
                    )
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = pickFolder) { Text("Change folder") }
                        TextButton(onClick = { model.refresh() }) { Text("Re-read") }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            Card(modifier = Modifier.fillMaxWidth().clickable(onClick = onPlans)) {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text("Plans", style = MaterialTheme.typography.titleMedium)
                        Text(">", style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(4.dp))
                    Note("Import, switch, archive or delete. A new target is a new plan file.")
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "Keep what is next in the shade",
                                style = MaterialTheme.typography.titleMedium,
                            )
                        }
                        Switch(
                            checked = nudges,
                            onCheckedChange = { on ->
                                if (on && permission.needed) permission.ask() else model.setNudges(on)
                            },
                        )
                    }
                    Spacer(Modifier.height(4.dp))
                    Note(
                        "A standing line saying whether today is a running day and which " +
                            "session is waiting if it is not. Silent, and it never changes " +
                            "because time passed: a session that has been waiting a fortnight " +
                            "reads exactly as it did on the first morning.",
                    )
                    Spacer(Modifier.height(8.dp))
                    Note("You never have to tell the app about a rest day. It works that out from what you ran.")
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("During a session", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Note(
                        if (cues.available) {
                            "A tone and a buzz at every step change, so the phone can stay in a " +
                                "pocket. Deliberately not speech: an engine that may not be " +
                                "installed, a two-second start-up and a voice over your podcast, " +
                                "for information a beep already carries."
                        } else {
                            "This device has neither a tone generator nor a vibrator the app can " +
                                "reach, so step changes will be silent. Keep the screen in view."
                        },
                    )
                    Spacer(Modifier.height(8.dp))
                    Note("The screen stays awake while a session is running.")
                    Spacer(Modifier.height(8.dp))
                    Note(
                        "GPS is a button on the session screen, off until you press it. On, a " +
                            "measured rep counts itself down and live pace shows against the " +
                            "target; off, the session runs from the clock and you type the " +
                            "distance. Either way it stops the moment you leave the screen.",
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        item {
            Card {
                Column(Modifier.padding(16.dp)) {
                    Text("What this app does not do", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    listOf(
                        "No account, no network permission, no cloud. Nothing leaves the phone.",
                        "No streaks and no badges. A missed week is a normal event.",
                        "No invented physiology: no fitness score, no readiness, no estimate of " +
                            "anything you did not do.",
                        "No jargon. The words at the foot of this screen are the whole " +
                            "vocabulary, and nothing from a running forum is ever added to it.",
                        "No background tracking. GPS runs only while a session is on screen, " +
                            "and without an internet permission a fix cannot leave the phone " +
                            "even in principle.",
                    ).forEach {
                        Row(Modifier.padding(vertical = 3.dp)) {
                            Text("-", style = MaterialTheme.typography.bodySmall)
                            Spacer(Modifier.width(6.dp))
                            Note(it)
                        }
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
        }

        // Last, because it is the one thing here that is read rather than changed. Settings
        // that do something come first; the reference you look up once sits at the end.
        item {
            WordsCard(
                // Recomputed from the log rather than read off the dashboard, so the card is
                // right on the first frame after a check-up and does not need a plan state.
                card = remember(plan, log) { plan?.let { PaceCards.of(it, log.tests) } },
            )
            Spacer(Modifier.height(14.dp))
        }

        item {
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            TextButton(onClick = { confirmForget = true }) { Text("Forget this folder") }
            Note(
                "Only forgets where it is. Nothing in the folder is touched, and choosing it " +
                    "again brings everything back.",
            )
            Spacer(Modifier.height(28.dp))
        }
    }

    if (confirmForget) {
        ConfirmDialog(
            title = "Forget the folder?",
            body = "Steady will stop looking at it and ask you to choose one again. Not a " +
                "single file is changed or deleted.",
            confirm = "Forget it",
            onDismiss = { confirmForget = false },
            onConfirm = {
                confirmForget = false
                model.forgetFolder()
            },
        )
    }
}

/**
 * The whole vocabulary, in one place, with this plan's own numbers against it.
 *
 * Every effort the plan uses, what it feels like, and what it is for -- the same table the
 * written plan opens with, which is the page people said they went back to. Built from the
 * plan file rather than hard-coded, so a plan that uses a word slightly differently says so
 * itself, and the paces are the reader's own rather than an example.
 */
@Composable
private fun WordsCard(card: PaceCard?) {
    val efforts = SteadyTheme.efforts
    Card {
        Column(Modifier.padding(16.dp)) {
            Text("The words", style = MaterialTheme.typography.titleMedium)
            Spacer(Modifier.height(4.dp))
            Note(
                "Every session in this plan is built out of these and nothing else. The " +
                    "breathing test is the real definition; the pace is only a check on it.",
            )

            if (card == null) {
                Spacer(Modifier.height(10.dp))
                Note("Install a plan and its own efforts appear here, with your paces against them.")
                return@Column
            }

            card.zones.forEach { zone ->
                Spacer(Modifier.height(14.dp))
                Word(zone, efforts.forEffort(zone.effort))
            }

            Spacer(Modifier.height(14.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            Note(
                if (card.fromFallback) {
                    "These paces are the plan's opening guess. Your first check-up replaces " +
                        "every one of them."
                } else {
                    "These paces come from your check-up on ${card.anchoredOn}. The next one " +
                        "moves all of them at once."
                },
            )
        }
    }
}

@Composable
private fun Word(zone: ResolvedZone, colour: Color) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        EffortDot(colour)
        Spacer(Modifier.width(8.dp))
        Text(
            zone.label,
            style = MaterialTheme.typography.titleSmall,
            modifier = Modifier.weight(1f),
        )
        Text(
            // An untimed effort has no pace and must not be given one: walking and pickups
            // are the two things in the plan nobody should be running to a number.
            if (zone.untimed) "no pace" else zone.range?.text?.plus(" /km") ?: "",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
    zone.breathTest?.let {
        Spacer(Modifier.height(3.dp))
        Text(it, style = MaterialTheme.typography.bodySmall)
    }
    zone.purpose?.let {
        Spacer(Modifier.height(3.dp))
        Note(it)
    }
}

/**
 * A SAF tree URI, as something a person can recognise.
 *
 * The raw string is 120 characters of percent-encoding, which tells nobody anything. The
 * last segment is the folder name, which is the part worth showing.
 */
private fun readable(token: String): String {
    val tail = token.substringAfterLast("%3A", "").ifBlank { token.substringAfterLast('/') }
    return tail.replace("%2F", "/").ifBlank { token }
}
