package com.gowthaman.steady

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
