package com.gowthaman.steady.ui

import android.content.Context
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import android.media.AudioAttributes
import android.media.AudioManager
import android.media.ToneGenerator
import android.os.Build
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.getSystemService
import android.app.Activity
import android.content.ContextWrapper
import com.gowthaman.steady.data.PlanFile

/**
 * Android's answers to the six things a screen cannot do by itself.
 *
 * All the Activity-result plumbing lives here. Each launcher is registered during
 * composition, because that is the only time one can be created -- which is why the common
 * declarations are `remember` functions rather than an interface.
 */

@Composable
actual fun rememberToaster(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { message: String -> Toast.makeText(context, message, Toast.LENGTH_SHORT).show() }
    }
}

@Composable
actual fun rememberSharer(): (String) -> Unit {
    val context = LocalContext.current
    return remember(context) {
        { text: String ->
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(intent, "Share"))
        }
    }
}

@Composable
actual fun rememberFolderPicker(onPicked: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            // The grant has to be taken here, while the pick is still fresh. Without it the
            // URI works until the process dies and then silently stops, which looks exactly
            // like lost data.
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
            onPicked(uri.toString())
        }
    }
    return { launcher.launch(null) }
}

@Composable
actual fun rememberPlanPicker(onRead: (String) -> Unit): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val text = runCatching {
                context.contentResolver.openInputStream(uri)?.use {
                    it.readBytes().toString(Charsets.UTF_8)
                }
            }.getOrNull()
            onRead(text ?: "")
        }
    }
    // The list is in :core, beside the app's own media type, because the picker and the
    // manifest's intent filters are two halves of the same promise: that a plan file can be
    // got into this app. It is a wide list on purpose -- the same plan arrives as our type,
    // as application/json, as text/plain or as an octet-stream depending entirely on which
    // app last wrote it, and a picker that cannot see the file the user is looking at is
    // indistinguishable from a broken one.
    return { launcher.launch(PlanFile.PICKER_TYPES) }
}

@Composable
actual fun rememberCues(): Cues {
    val context = LocalContext.current
    return remember(context) { AndroidCues(context) }
}

/**
 * A tone and a buzz at each step change.
 *
 * Deliberately not speech. Text-to-speech means an engine that may not be installed, a
 * language that may not match, a two-second initialisation and a voice that talks over a
 * podcast; a double beep and a buzz carry the same information -- "the step changed, look if
 * you want to" -- and work the first time on every device.
 */
private class AndroidCues(context: Context) : Cues {

    private val vibrator: Vibrator? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        context.getSystemService<VibratorManager>()?.defaultVibrator
    } else {
        @Suppress("DEPRECATION")
        context.getSystemService<Vibrator>()
    }

    private val tone: ToneGenerator? = runCatching {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
    }.getOrNull()

    override val available: Boolean get() = tone != null || vibrator?.hasVibrator() == true

    override fun step(spoken: String) {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP, 180)
        buzz(longArrayOf(0, 120))
    }

    override fun finish() {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 350)
        buzz(longArrayOf(0, 180, 120, 180))
    }

    private fun buzz(pattern: LongArray) {
        val v = vibrator ?: return
        if (!v.hasVibrator()) return
        runCatching {
            v.vibrate(VibrationEffect.createWaveform(pattern, -1))
        }
    }
}

@Composable
actual fun rememberNotificationPermission(
    onResult: (granted: Boolean) -> Unit,
): NotificationPermission {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted -> onResult(granted) }

    return remember(context, launcher) {
        object : NotificationPermission {
            // Android 13 added the runtime permission; before that, posting is allowed.
            override val needed: Boolean
                get() = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(
                        context,
                        Manifest.permission.POST_NOTIFICATIONS,
                    ) != PackageManager.PERMISSION_GRANTED

            override fun ask() = launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

@Composable
actual fun KeepAwake(enabled: Boolean) {
    val context = LocalContext.current
    val window = remember(context) { context.findActivity()?.window }
    DisposableEffect(window, enabled) {
        if (enabled) window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
}

@Composable
actual fun BackHandler(enabled: Boolean, onBack: () -> Unit) {
    androidx.activity.compose.BackHandler(enabled = enabled, onBack = onBack)
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}
