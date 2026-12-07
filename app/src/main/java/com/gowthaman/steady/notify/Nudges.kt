package com.gowthaman.steady.notify

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.getSystemService
import java.util.Calendar

/**
 * Keeping the shade honest once a day.
 *
 * The notification only goes stale for one reason: the day rolls over and a rest day becomes
 * a running day. So this is a single inexact alarm just after four in the morning, and
 * nothing else. Inexact deliberately -- there is no moment this has to happen at, and an
 * exact alarm is a thing to ask the user's permission for, which would be asking for
 * something that does not matter.
 *
 * Everything else that could change the answer happens while the app is open, and the app
 * re-posts on every refresh.
 */
object Nudges {

    private const val REQUEST = 101
    private const val HOUR = 4

    fun schedule(context: Context) {
        val manager = context.getSystemService<AlarmManager>() ?: return
        val at = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, HOUR)
            set(Calendar.MINUTE, 10)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
            if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
        }
        runCatching {
            manager.setInexactRepeating(
                AlarmManager.RTC,
                at.timeInMillis,
                AlarmManager.INTERVAL_DAY,
                pending(context),
            )
        }
    }

    fun cancel(context: Context) {
        context.getSystemService<AlarmManager>()?.cancel(pending(context))
        Nudge.cancel(context)
    }

    /** Switched on or off from Settings; both paths end here. */
    fun apply(context: Context, enabled: Boolean) {
        if (enabled) schedule(context) else cancel(context)
    }

    private fun pending(context: Context): PendingIntent = PendingIntent.getBroadcast(
        context,
        REQUEST,
        Intent(context, NudgeReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )
}

/**
 * The daily tick.
 *
 * Reading the folder means a couple of dozen content-provider queries, which is far too slow
 * for a receiver's main thread, so the work goes on a thread inside `goAsync`.
 */
class NudgeReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val finish = goAsync()
        Thread {
            try {
                Nudge.refresh(context)
            } finally {
                finish.finish()
            }
        }.start()
    }
}

/**
 * A reboot or an app update drops every pending alarm, so both re-arm it.
 *
 * And both re-post immediately: after a restart the shade is empty, and the whole promise of
 * this notification is that it is simply there.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val finish = goAsync()
        Thread {
            try {
                Nudges.schedule(context)
                Nudge.refresh(context)
            } finally {
                finish.finish()
            }
        }.start()
    }
}
