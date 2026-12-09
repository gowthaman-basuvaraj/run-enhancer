package com.gowthaman.steady

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import com.gowthaman.steady.notify.Nudge
import com.gowthaman.steady.notify.Nudges
import com.gowthaman.steady.ui.Root
import com.gowthaman.steady.ui.theme.SteadyTheme

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        val splash = installSplashScreen()
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        // Hold the splash while the folder is being read, so the first thing you see is the
        // session you are due rather than an empty screen that fills in a beat later.
        // Capped, because a folder on a card that has been removed must never leave the
        // splash up indefinitely.
        val startedAt = System.currentTimeMillis()
        splash.setKeepOnScreenCondition {
            vm.model.status.value == AppModel.Status.LOADING &&
                System.currentTimeMillis() - startedAt < MAX_SPLASH_HOLD_MS
        }

        setContent {
            SteadyTheme {
                Root(vm.model)
            }
        }

        openedFile(intent)
    }

    /**
     * A plan file tapped while Steady was already running.
     *
     * The activity is `singleTask`, so the system brings this one forward and delivers the
     * new intent here instead of starting a second copy of the app. Without it, opening a
     * plan from a file manager would leave two Steadys in the recents list, each with its
     * own idea of what is going on.
     */
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openedFile(intent)
    }

    /**
     * Reads a plan file the system has handed over, and offers it.
     *
     * Reading happens here because the URI is Android's and the permission to read it is
     * granted to this activity for this intent only -- a `content://` URI held onto and read
     * later is a `SecurityException` waiting to happen. What goes into the model is the
     * text, which is all :core has ever wanted.
     *
     * Nothing is installed. [AppModel.offerPlan] parses it and asks.
     */
    private fun openedFile(intent: Intent?) {
        val uri: Uri? = when (intent?.action) {
            Intent.ACTION_VIEW -> intent.data
            Intent.ACTION_SEND ->
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
            else -> null
        }
        if (uri == null) return

        // A file that cannot be read is a refusal with a reason, not a crash and not
        // silence: the commonest cause is a provider that has already revoked the grant,
        // and the only useful thing to do is say so.
        val text = runCatching {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull()

        vm.model.offerPlan(text ?: "")
    }

    override fun onResume() {
        super.onResume()
        // Re-read the folder, so a run logged on a laptop -- or pulled in by a sync client
        // while the app sat in the background -- is there when you look.
        vm.model.refresh()
    }

    override fun onStop() {
        super.onStop()
        // The shade is updated on the way out rather than on every keystroke: by now the
        // folder has been re-read and whatever was logged this session is in the answer.
        Nudges.apply(this, vm.model.nudges.value)
        Nudge.apply(this, vm.model)
    }

    private companion object {
        const val MAX_SPLASH_HOLD_MS = 1500L
    }
}
