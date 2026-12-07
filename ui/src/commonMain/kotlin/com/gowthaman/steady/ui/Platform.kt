package com.gowthaman.steady.ui

import androidx.compose.runtime.Composable

/**
 * The six things a screen cannot do by itself.
 *
 * Everything else in this module is the same Compose on every platform. These are the places
 * where showing the same screen means asking two operating systems for genuinely different
 * things -- a folder, a file, a vibration, the back button -- and no amount of abstraction
 * makes them one API.
 *
 * They are `remember` functions returning a lambda rather than an interface, because on
 * Android two of them must be registered during composition: an Activity result launcher
 * cannot be created on demand from a click handler. Expressing that honestly here beats an
 * interface that happens to be unimplementable on the platform it exists for.
 */

/** Shows a short, self-dismissing message. A toast on Android. */
@Composable
expect fun rememberToaster(): (String) -> Unit

/** Hands [text] to whatever the system uses for sharing. */
@Composable
expect fun rememberSharer(): (String) -> Unit

/**
 * Asks for a folder to keep the training log in, and reports back what was chosen.
 *
 * The string handed to [onPicked] is opaque -- a SAF tree URI on Android -- and goes straight
 * to `AppModel.useFolder`, which does not interpret it either. Whatever the platform must do
 * to keep access across restarts has already happened by then.
 */
@Composable
expect fun rememberFolderPicker(onPicked: (String) -> Unit): () -> Unit

/**
 * Asks for a plan file and hands back its text.
 *
 * Text rather than a path or a stream, because a plan is a document that gets read once:
 * `AppModel.importPlan` wants the characters, and everything about how they were obtained is
 * the platform's business.
 */
@Composable
expect fun rememberPlanPicker(onRead: (String) -> Unit): () -> Unit

/**
 * The cues a guided session gives while the phone is in a pocket.
 *
 * The run screen is the one screen nobody is looking at. A step change has to be audible or
 * felt, or the session is being run from memory -- which is what the app exists to replace.
 */
@Composable
expect fun rememberCues(): Cues

interface Cues {
    /** A step is starting. [spoken] is said aloud where the platform can; always felt. */
    fun step(spoken: String)

    /** The session is over. */
    fun finish()

    /** Whether anything will actually be heard, so Settings can say so rather than lie. */
    val available: Boolean
}

/**
 * Where you are, while a session is running.
 *
 * A seam rather than a detail because every part of it is platform-shaped: a permission, a
 * provider, a callback. What it is *not* responsible for is deciding what the fixes mean --
 * which ones to believe, how far apart they are, how to turn them into a pace worth showing.
 * All of that is [com.gowthaman.steady.logic.Track], in :core, because none of it is Android.
 *
 * Nothing here runs in the background. The session screen keeps the display awake and the
 * tracker lives exactly as long as that screen does; there is no foreground service and no
 * notification, because a running app that quietly keeps a GPS fix after you have left it is
 * a thing people are right to resent.
 */
@Composable
expect fun rememberTracker(): Tracker

interface Tracker {
    /**
     * Read during composition, so a screen redraws as it changes.
     *
     * Implementations back this with snapshot state; it is a property rather than a flow so
     * that a screen can simply read it.
     */
    val state: TrackerState

    /** Asks for permission if it is needed, then starts. Safe to call twice. */
    fun start()

    fun stop()
}

data class TrackerState(
    /** False where there is no location hardware the app can reach. */
    val available: Boolean = false,
    val granted: Boolean = false,
    val running: Boolean = false,
    /** Metres since [Tracker.start], from the fixes that were believed. */
    val distanceM: Double = 0.0,
    /** Averaged over the last stretch, never over the last fix. Null until it means something. */
    val livePaceSecPerKm: Int? = null,
    /** How sure the last believed fix was, in metres. Null before the first one. */
    val accuracyM: Float? = null,
    val fixes: Int = 0,
    /** Set when the platform refused: no permission, no provider, location switched off. */
    val problem: String? = null,
) {
    /** True once there is a distance worth showing rather than a hopeful zero. */
    val hasFix: Boolean get() = fixes >= 2
}

/**
 * Permission to put a line in the notification shade.
 *
 * [NotificationPermission.needed] is false where there is nothing to ask for -- Android
 * before 13 posts without asking -- and the caller then treats it as already given.
 */
@Composable
expect fun rememberNotificationPermission(onResult: (granted: Boolean) -> Unit): NotificationPermission

interface NotificationPermission {
    val needed: Boolean
    fun ask()
}

/** Keeps the screen awake while a guided session is running. */
@Composable
expect fun KeepAwake(enabled: Boolean)

/** The system back gesture, handled by the screen that is showing. */
@Composable
expect fun BackHandler(enabled: Boolean, onBack: () -> Unit)
