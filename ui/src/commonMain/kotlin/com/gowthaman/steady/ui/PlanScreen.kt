package com.gowthaman.steady.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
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
import com.gowthaman.steady.data.WeekKind
import com.gowthaman.steady.logic.PhaseProgress
import com.gowthaman.steady.logic.PlanState
import com.gowthaman.steady.logic.WeekProgress

/**
 * The whole plan, and where you are in it.
 *
 * This is the screen that answers "why am I running this slowly" at week three of phase one,
 * which is the moment a plan is most likely to be abandoned. So every phase shows what
 * passing it is supposed to mean, in the words it was written in, before it shows any weeks.
 */
@Composable
fun PlanScreen(model: AppModel) {
    val state by model.state.collectAsState()
    val planState = state ?: return
    var expanded by remember { mutableStateOf<String?>(planState.currentPhase?.phase?.id) }

    LazyColumn(Modifier.fillMaxWidth(), contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp)) {
        item {
            Text(planState.plan.name, style = MaterialTheme.typography.titleLarge)
            planState.plan.subtitle?.let {
                Spacer(Modifier.height(2.dp))
                Note(it)
            }
            Spacer(Modifier.height(6.dp))
            Text(planState.plan.goal.statement, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(16.dp))
        }

        items(planState.phases, key = { it.phase.id }) { progress ->
            PhaseCard(
                planState = planState,
                progress = progress,
                expanded = expanded == progress.phase.id,
                onToggle = {
                    expanded = if (expanded == progress.phase.id) null else progress.phase.id
                },
            )
            Spacer(Modifier.height(10.dp))
        }

        if (planState.plan.notes.isNotEmpty()) {
            item {
                SectionTitle("Standing rules")
                planState.plan.notes.forEach {
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text("-", style = MaterialTheme.typography.bodySmall)
                        Spacer(Modifier.width(6.dp))
                        Note(it)
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
}

@Composable
private fun PhaseCard(
    planState: PlanState,
    progress: PhaseProgress,
    expanded: Boolean,
    onToggle: () -> Unit,
) {
    val isCurrent = planState.currentPhase?.phase?.id == progress.phase.id
    val number = planState.plan.displayNumber(progress.phase)

    Card(
        colors = CardDefaults.cardColors(
            containerColor = if (isCurrent) MaterialTheme.colorScheme.primaryContainer
            else MaterialTheme.colorScheme.surface,
        ),
        modifier = Modifier.fillMaxWidth().clickable(onClick = onToggle),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (number == 0) "0" else number.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(18.dp),
                )
                Text(
                    progress.phase.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Pill(
                    when {
                        isCurrent -> "current"
                        progress.finished -> "done"
                        progress.started -> "started"
                        else -> "ahead"
                    },
                    if (isCurrent) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            Spacer(Modifier.height(8.dp))
            Text(progress.phase.outcome.headline, style = MaterialTheme.typography.bodyMedium)
            Spacer(Modifier.height(6.dp))
            Note(
                "${progress.weeksDone} of ${progress.weeks.size} weeks, ${progress.runs} runs" +
                    if (progress.extensionsUsed > 0) ", extended ${progress.extensionsUsed}x" else "",
            )
            Spacer(Modifier.height(6.dp))
            ProgressBar(
                if (progress.weeks.isEmpty()) 0f
                else progress.weeksDone.toFloat() / progress.weeks.size,
            )

            AnimatedVisibility(expanded) {
                Column {
                    Spacer(Modifier.height(14.dp))
                    Note(progress.phase.intent)

                    if (progress.phase.outcome.markers.isNotEmpty()) {
                        Spacer(Modifier.height(10.dp))
                        progress.phase.outcome.markers.forEach { marker ->
                            Line(marker.label, marker.value)
                        }
                    }

                    progress.phase.gate?.let { gate ->
                        Spacer(Modifier.height(10.dp))
                        SectionTitle("Gate")
                        gate.criteria.forEach { criterion ->
                            Row(Modifier.padding(vertical = 2.dp)) {
                                Text("-", style = MaterialTheme.typography.bodySmall)
                                Spacer(Modifier.width(6.dp))
                                Note(criterion.label ?: "a criterion")
                            }
                        }
                    }

                    Spacer(Modifier.height(12.dp))
                    SectionTitle("Weeks")
                    progress.weeks.forEach { week ->
                        WeekBlock(week)
                        HorizontalDivider(
                            Modifier.padding(vertical = 6.dp),
                            color = MaterialTheme.colorScheme.outlineVariant,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun WeekBlock(week: WeekProgress) {
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(
                "Week ${week.occurrence.number}" +
                    if (week.occurrence.repeated) " (repeat)" else "",
                style = MaterialTheme.typography.labelLarge,
            )
            Text(
                when (week.week.kind) {
                    WeekKind.RESET -> "reset"
                    WeekKind.TEST -> "check-up"
                    WeekKind.TAPER -> "taper"
                    WeekKind.BUILD -> if (week.complete) "done" else ""
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        week.slots.forEach { slot ->
            Row(Modifier.fillMaxWidth().padding(top = 3.dp)) {
                Text(
                    when (slot.link?.status) {
                        LinkStatus.DONE -> "x"
                        LinkStatus.PARTIAL -> "~"
                        LinkStatus.SKIPPED -> "-"
                        null -> "."
                    },
                    style = com.gowthaman.steady.ui.theme.MonoNumber,
                    modifier = Modifier.width(16.dp),
                )
                Text(
                    slot.session.title + if (slot.slot.optional) "  (optional)" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (slot.satisfied) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
