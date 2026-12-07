package com.gowthaman.steady.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.gowthaman.steady.logic.Fix
import com.gowthaman.steady.logic.Track

/**
 * Android's answer to "where am I", using the platform's own location manager.
 *
 * `LocationManager` rather than the fused provider from Play Services, for two reasons: this
 * app has no other Google dependency and is not about to acquire one for a single API, and
 * the GPS provider is the honest thing to ask for when the question is "how far have I
 * actually run" -- fused will happily answer from wifi and cell towers, which is a fine way
 * to find a restaurant and a terrible way to measure a 400 metre rep.
 *
 * Everything about what the fixes *mean* is in [Track], in :core. This class asks for
 * permission, subscribes, and hands them over.
 */
@Composable
actual fun rememberTracker(): Tracker {
    val context = LocalContext.current
    val manager = remember(context) { context.getSystemService<LocationManager>() }
    val track = remember { Track() }

    var state by remember {
        mutableStateOf(
            TrackerState(
                available = manager?.allProviders?.contains(LocationManager.GPS_PROVIDER) == true,
                granted = context.hasLocationPermission(),
            )
        )
    }
    var wanted by remember { mutableStateOf(false) }

    val permission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        state = state.copy(
            granted = granted,
            problem = if (granted) null else "Location permission refused, so distance will come from you.",
        )
        // The ask was made because somebody pressed start; honour that once it is answered.
        if (granted) wanted = true
    }

    val listener = remember {
        object : LocationListener {
            override fun onLocationChanged(location: Location) {
                val accepted = track.add(
                    Fix(
                        latitude = location.latitude,
                        longitude = location.longitude,
                        timeMs = location.time,
                        // A provider that will not say how sure it is gets treated as sure
                        // enough: refusing every fix from it would be worse than the noise.
                        accuracyM = if (location.hasAccuracy()) location.accuracy else 10f,
                    )
                )
                state = state.copy(
                    distanceM = track.distanceM,
                    livePaceSecPerKm = track.livePaceSecPerKm(),
                    accuracyM = if (accepted && location.hasAccuracy()) location.accuracy else state.accuracyM,
                    fixes = track.fixes,
                    problem = null,
                )
            }

            // The three the interface used to demand. Empty on purpose: a provider going
            // temporarily unavailable is a normal thing under a bridge, and reacting to it
            // would only produce a message that is wrong by the time it is read.
            @Deprecated("Required below API 29", ReplaceWith(""))
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) {
                state = state.copy(problem = "Location is switched off on this phone.")
            }
        }
    }

    // Subscribed for exactly as long as the screen is composed, which is exactly as long as
    // the session is on screen. No service, no notification, nothing left running.
    DisposableEffect(wanted, state.granted) {
        // Checked here rather than trusted from state: a permission can be taken away while
        // the app is running, and this is the instant before the call that needs it.
        val allowed = context.hasLocationPermission()
        val run = wanted && allowed && manager != null
        if (run) {
            // An explicit catch rather than runCatching: lint reads the one and not the
            // other, and it is right to insist -- a permission revoked between the check
            // above and this call throws, and a crash on a start button is a bad way to
            // find out.
            val started = try {
                manager.requestLocationUpdates(LocationManager.GPS_PROVIDER, 1_000L, 0f, listener)
                true
            } catch (denied: SecurityException) {
                false
            } catch (broken: IllegalArgumentException) {
                // No GPS provider on this device at all.
                false
            }
            state = state.copy(
                granted = allowed,
                running = started,
                problem = if (started) null else "This phone would not start the GPS.",
            )
        }
        onDispose {
            if (run) {
                runCatching { manager?.removeUpdates(listener) }
                state = state.copy(running = false)
            }
        }
    }

    // A snapshot, not a getter: `override val state get() = state` resolves to the object's
    // own property and recurses forever, and it compiles perfectly happily.
    val current = state
    return remember(current) {
        object : Tracker {
            override val state: TrackerState = current

            override fun start() {
                if (!current.granted) {
                    permission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
                    return
                }
                wanted = true
            }

            override fun stop() {
                wanted = false
            }
        }
    }
}

private fun Context.hasLocationPermission(): Boolean =
    ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) ==
        PackageManager.PERMISSION_GRANTED
