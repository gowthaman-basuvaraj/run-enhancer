package com.gowthaman.steady.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember

/**
 * Stubs, so the canary can compile.
 *
 * This target is never shipped and never run. It exists to be built, because it is the only
 * thing that can tell us shared UI has reached for a Context, a Toast or java.time: the
 * Android target has all three and compiles them without a word.
 *
 * They are empty rather than TODO() on purpose. A TODO() would be a runtime failure waiting
 * for a run that never happens, and would read as unfinished work rather than as a
 * deliberate no-op. If these screens ever do ship for the web, these are the six places to
 * start -- and the compiler will not let anyone forget them, because nothing else in this
 * module is allowed to be platform-specific.
 */

@Composable
actual fun rememberToaster(): (String) -> Unit = remember { {} }

@Composable
actual fun rememberSharer(): (String) -> Unit = remember { {} }

@Composable
actual fun rememberFolderPicker(onPicked: (String) -> Unit): () -> Unit = remember { {} }

@Composable
actual fun rememberPlanPicker(onRead: (String) -> Unit): () -> Unit = remember { {} }

@Composable
actual fun rememberCues(): Cues = remember {
    object : Cues {
        // Nothing will be heard, and Settings says so rather than claiming otherwise.
        override val available: Boolean get() = false
        override fun step(spoken: String) = Unit
        override fun finish() = Unit
    }
}

@Composable
actual fun rememberTracker(): Tracker = remember {
    object : Tracker {
        // Says so rather than pretending: the run screen hides the control entirely when
        // there is nothing behind it.
        override val state = TrackerState(available = false)
        override fun start() = Unit
        override fun stop() = Unit
    }
}

@Composable
actual fun rememberNotificationPermission(
    onResult: (granted: Boolean) -> Unit,
): NotificationPermission = remember {
    object : NotificationPermission {
        override val needed: Boolean get() = false
        override fun ask() = Unit
    }
}

@Composable
actual fun KeepAwake(enabled: Boolean) = Unit

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) = Unit
