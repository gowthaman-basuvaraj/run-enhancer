package com.gowthaman.steady.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.gowthaman.steady.AppModel

/**
 * Where the app can be.
 *
 * Hand-rolled rather than a navigation library, because there are seven places and no deep
 * links: a sealed interface in one `remember` is less code than the dependency, and the back
 * gesture is one seam ([BackHandler]) rather than a graph to configure.
 */
sealed interface Screen {
    data object Today : Screen
    data object Plan : Screen
    data object Progress : Screen
    data object Settings : Screen

    /** A guided session. Full screen, no bottom bar: you are running. */
    data class Run(val sessionId: String) : Screen

    data object Plans : Screen
}

private val tabs = listOf(Screen.Today, Screen.Plan, Screen.Progress, Screen.Settings)

@Composable
fun Root(model: AppModel) {
    val status by model.status.collectAsState()
    val offered by model.offered.collectAsState()
    val installed by model.installed.collectAsState()
    val folder by model.folder.collectAsState()
    val pickFolder = rememberFolderPicker { model.useFolder(it) }

    when (status) {
        AppModel.Status.NO_FOLDER -> FolderGate(model)
        AppModel.Status.LOADING -> Loading()
        AppModel.Status.UNREADABLE -> Unreadable(model)
        AppModel.Status.READY -> Ready(model)
    }

    // Outside the `when`, because a plan file can be opened at any moment -- including on
    // the first launch, before a folder exists, which is exactly when a dialog that only
    // appears on the main screen would be swallowed in silence.
    offered?.let { offer ->
        OfferedPlanDialog(
            offer = offer,
            existing = installed.mapNotNull { it.plan }.firstOrNull { it.id == offer.plan?.id },
            hasFolder = folder != null,
            onDismiss = { model.dismissOffered() },
            onAccept = { use -> model.acceptOffered(use) },
            onChooseFolder = {
                model.dismissOffered()
                pickFolder()
            },
        )
    }
}

@Composable
private fun Loading() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator()
    }
}

/**
 * The first screen, once and once only: where should the training live?
 *
 * Says what the folder is for before asking for it. A permission prompt with no explanation
 * is the fastest way to lose somebody on the first launch, and this one is asking for a
 * folder it intends to share with another app.
 */
@Composable
private fun FolderGate(model: AppModel) {
    val pick = rememberFolderPicker { model.useFolder(it) }
    Box(
        Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("Steady", style = MaterialTheme.typography.headlineMedium)
            Spacer(Modifier.height(14.dp))
            Text(
                "Pick a folder to keep your training in. Plain files, on your phone, in a " +
                    "folder you choose, so a sync client can carry them and your laptop can " +
                    "read them.",
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(10.dp))
            Text(
                "If you already use Uncomplicated, pick the same folder: your runs are " +
                    "already there and both apps will read them.",
                style = MaterialTheme.typography.bodySmall,
                textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = pick) { Text("Choose a folder") }
        }
    }
}

@Composable
private fun Unreadable(model: AppModel) {
    val pick = rememberFolderPicker { model.useFolder(it) }
    val installed by model.installed.collectAsState()
    Box(
        Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text("That folder cannot be read", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            val problems = installed.flatMap { it.problems }
            if (problems.isEmpty()) {
                Note(
                    "The folder may have moved, or the permission may have lapsed. Choosing it " +
                        "again fixes it; nothing has been lost.",
                )
            } else {
                problems.take(4).forEach { Note("- $it") }
            }
            Spacer(Modifier.height(20.dp))
            Button(onClick = pick) { Text("Choose the folder again") }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(onClick = { model.refresh() }) { Text("Try again") }
        }
    }
}

@Composable
private fun Ready(model: AppModel) {
    var screen: Screen by remember { mutableStateOf(Screen.Today) }
    val plan by model.plan.collectAsState()
    val notice by model.notice.collectAsState()
    val snackbar = remember { SnackbarHostState() }

    LaunchedEffect(notice) {
        val message = notice ?: return@LaunchedEffect
        snackbar.showSnackbar(message)
        model.noticeShown()
    }

    // Inside a session, back leaves the session rather than the app.
    BackHandler(enabled = screen !is Screen.Today) {
        screen = if (screen is Screen.Run) Screen.Today else Screen.Today
    }

    val current = screen
    if (current is Screen.Run) {
        RunScreen(
            model = model,
            sessionId = current.sessionId,
            onDone = { screen = Screen.Today },
        )
        return
    }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            NavigationBar {
                tabs.forEach { tab ->
                    NavigationBarItem(
                        selected = screen == tab,
                        onClick = { screen = tab },
                        icon = { Icon(iconFor(tab), contentDescription = null) },
                        label = { Text(labelFor(tab)) },
                    )
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (screen) {
                Screen.Today -> if (plan == null) {
                    NoPlan(model)
                } else {
                    TodayScreen(
                        model = model,
                        onStart = { screen = Screen.Run(it) },
                        onSeePlan = { screen = Screen.Plan },
                    )
                }
                Screen.Plan -> if (plan == null) NoPlan(model) else PlanScreen(model)
                Screen.Progress -> if (plan == null) NoPlan(model) else ProgressScreen(model)
                Screen.Settings -> SettingsScreen(model, onPlans = { screen = Screen.Plans })
                Screen.Plans -> PlansScreen(model, onBack = { screen = Screen.Settings })
                is Screen.Run -> Unit
            }
        }
    }
}

/**
 * A folder with no plan in it.
 *
 * Not an error: it is the normal state of a folder that has only ever been used by
 * Uncomplicated. The only thing missing is a plan file, so that is the only thing offered.
 */
@Composable
private fun NoPlan(model: AppModel) {
    val toast = rememberToaster()
    val pick = rememberPlanPicker { text ->
        val problems = model.importPlan(text)
        if (problems.isNotEmpty()) toast(problems.first())
    }
    Box(
        Modifier.fillMaxSize().safeDrawingPadding().padding(28.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Text("No plan yet", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(12.dp))
            Note(
                "A plan is a JSON file: a goal, a pace anchor, a library of sessions and " +
                    "phases of weeks with a test at the end of each. Import one and this screen " +
                    "becomes the next thing to run.",
                Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(22.dp))
            Button(onClick = pick) { Text("Import a plan file") }
        }
    }
}

private fun labelFor(screen: Screen): String = when (screen) {
    Screen.Today -> "Today"
    Screen.Plan -> "Plan"
    Screen.Progress -> "Progress"
    Screen.Settings -> "Settings"
    else -> ""
}

@Composable
private fun iconFor(screen: Screen) = when (screen) {
    Screen.Plan -> SteadyIcons.Grid
    Screen.Progress -> SteadyIcons.Bars
    Screen.Settings -> Icons.Filled.Settings
    else -> Icons.Filled.Home
}
