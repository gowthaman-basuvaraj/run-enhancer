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
import androidx.compose.foundation.lazy.items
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
import com.gowthaman.steady.data.Plan
import com.gowthaman.steady.data.Plans

/**
 * Every plan in the folder, and what can be done with it.
 *
 * Three verbs, and the difference between them is the whole screen: **use** makes a plan the
 * current one, **archive** puts it aside and keeps every row of its history, and **delete**
 * removes the plan and its records while leaving the runs where they are. Archive is offered
 * first and described plainly, because it is almost always what somebody actually wants.
 */
@Composable
fun PlansScreen(model: AppModel, onBack: () -> Unit) {
    val installed by model.installed.collectAsState()
    val log by model.log.collectAsState()
    val active by model.plan.collectAsState()
    val toast = rememberToaster()

    var confirmDelete by remember { mutableStateOf<Plan?>(null) }
    var problems by remember { mutableStateOf<List<String>>(emptyList()) }

    val import = rememberPlanPicker { text ->
        val found = model.importPlan(text)
        problems = found
        if (found.isEmpty()) toast("Plan added")
    }

    val archived = Plans.archivedIds(log.events)
    val readable = installed.mapNotNull { it.plan }
    val ordered = Plans.ordered(readable, log.events)

    LazyColumn(Modifier.fillMaxWidth(), contentPadding = PaddingValues(16.dp)) {
        item {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onBack) { Text("< Settings") }
            }
            Spacer(Modifier.height(4.dp))
            Text("Plans", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Note(
                "A plan is a file in the folder. Importing one copies it in; nothing is " +
                    "downloaded and nothing is sent anywhere.",
            )
            Spacer(Modifier.height(12.dp))
            Button(onClick = import) { Text("Import a plan file") }
            Spacer(Modifier.height(16.dp))
        }

        if (problems.isNotEmpty()) {
            item {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = MaterialTheme.colorScheme.errorContainer,
                    ),
                ) {
                    Column(Modifier.padding(14.dp)) {
                        Text(
                            "That file is not a usable plan",
                            style = MaterialTheme.typography.titleSmall,
                        )
                        Spacer(Modifier.height(6.dp))
                        problems.take(6).forEach {
                            Text(
                                "- $it",
                                style = MaterialTheme.typography.bodySmall,
                                modifier = Modifier.padding(bottom = 2.dp),
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        TextButton(onClick = { problems = emptyList() }) { Text("Dismiss") }
                    }
                }
                Spacer(Modifier.height(14.dp))
            }
        }

        items(ordered, key = { it.id }) { plan ->
            PlanRow(
                plan = plan,
                isActive = plan.id == active?.id,
                isArchived = plan.id in archived,
                sessionsLogged = log.links.count { it.planId == plan.id },
                onUse = { model.activatePlan(plan.id) },
                onArchive = { model.archivePlan(plan.id) },
                onDelete = { confirmDelete = plan },
            )
            Spacer(Modifier.height(10.dp))
        }

        val broken = installed.filter { it.plan == null }
        if (broken.isNotEmpty()) {
            item {
                SectionTitle("Files that will not read")
                broken.forEach { entry ->
                    Text(entry.fileName, style = MaterialTheme.typography.bodyMedium)
                    entry.problems.take(3).forEach { Note("- $it") }
                    Spacer(Modifier.height(6.dp))
                }
            }
        }

        item { Spacer(Modifier.height(28.dp)) }
    }

    confirmDelete?.let { plan ->
        val rows = log.links.count { it.planId == plan.id } +
            log.tests.count { it.planId == plan.id } +
            log.events.count { it.planId == plan.id }
        ConfirmDialog(
            title = "Delete ${plan.name}?",
            body = "This removes the plan file and the $rows rows Steady recorded about it: " +
                "which run satisfied which session, your check-up results for it, and the " +
                "decisions you made at its gates.\n\n" +
                "Your runs stay in the folder - they happened. The plan does not come back.\n\n" +
                "Archiving keeps all of it and is almost certainly what you want.",
            confirm = "Delete it",
            onDismiss = { confirmDelete = null },
            onConfirm = {
                model.deletePlan(plan.id)
                confirmDelete = null
            },
        )
    }
}

@Composable
private fun PlanRow(
    plan: Plan,
    isActive: Boolean,
    isArchived: Boolean,
    sessionsLogged: Int,
    onUse: () -> Unit,
    onArchive: () -> Unit,
    onDelete: () -> Unit,
) {
    Card(
        colors = CardDefaults.cardColors(
            containerColor = when {
                isActive -> MaterialTheme.colorScheme.primaryContainer
                isArchived -> MaterialTheme.colorScheme.surfaceVariant
                else -> MaterialTheme.colorScheme.surface
            },
        ),
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    plan.name,
                    style = MaterialTheme.typography.titleMedium,
                    modifier = Modifier.weight(1f),
                )
                Pill(
                    when {
                        isActive -> "running"
                        isArchived -> "archived"
                        else -> "idle"
                    },
                    if (isActive) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            Spacer(Modifier.height(4.dp))
            Note(plan.goal.statement)
            Spacer(Modifier.height(6.dp))
            Note(
                "${plan.phases.size} phases, ${plan.phases.sumOf { it.weeks.size }} weeks, " +
                    "$sessionsLogged sessions logged",
            )
            plan.supersedes?.let {
                Spacer(Modifier.height(4.dp))
                Note("Continues from $it.")
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!isActive) {
                    OutlinedButton(onClick = onUse) {
                        Text(if (isArchived) "Bring back" else "Use this one")
                    }
                }
                if (!isArchived) {
                    TextButton(onClick = onArchive) { Text("Archive") }
                }
                TextButton(onClick = onDelete) { Text("Delete") }
            }
        }
    }
}
