package com.gowthaman.steady.notify

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.content.getSystemService
import com.gowthaman.steady.AppModel
import com.gowthaman.steady.MainActivity
import com.gowthaman.steady.R
import com.gowthaman.steady.data.Repo
import com.gowthaman.steady.data.SafStore
import com.gowthaman.steady.data.SharedPrefsStore
import com.gowthaman.steady.data.Plans
import com.gowthaman.steady.data.today
import com.gowthaman.steady.logic.Advisor
import com.gowthaman.steady.logic.PlanStates
import android.net.Uri

/**
 * What is next, kept in the notification shade.
 *
 * Ongoing and silent. Not a reminder in the usual sense -- there is no time of day it fires
 * at and nothing it asks you to do before a deadline. It is a line that is simply *there*
 * when you unlock the phone, saying whether today is a running day and which session is
 * waiting if it is not.
 *
 * It never changes because time passed. A session that has been waiting a fortnight reads
 * exactly as it did on the first morning, because being unable to train is a normal part of
 * training, and a notification that counts the days is one people turn off.
 */
object Nudge {

    private const val CHANNEL = "next"
    private const val ID = 1

    /**
     * Reads the folder and posts, or takes the notification down.
     *
     * Synchronous and slow enough to matter -- a SAF folder is a content provider query per
     * file -- so callers run it off the main thread. The receiver does it inside goAsync.
     */
    fun refresh(context: Context) {
        val prefs = SharedPrefsStore(context)
        if (prefs.getString("nudges") != "true") {
            cancel(context)
            return
        }
        val advice = compute(context)
        if (advice == null || advice.kind == Advisor.Kind.NOTHING) {
            cancel(context)
            return
        }
        post(context, advice)
    }

    /**
     * Today's advice from the folder, or null when there is nothing to say.
     *
     * The same functions the app and the CLI use, so a notification can never disagree with
     * the screen behind it.
     */
    fun compute(context: Context): Advisor.Advice? {
        val token = SharedPrefsStore(context).getString("folder") ?: return null
        val store = runCatching { SafStore(context, Uri.parse(token)) }.getOrNull() ?: return null
        val repo = Repo(store)
        val plans = runCatching { repo.plans() }.getOrNull()?.mapNotNull { it.plan } ?: return null
        val log = runCatching { repo.log() }.getOrNull() ?: return null
        val plan = Plans.active(plans, log.events) ?: return null
        return Advisor.advise(PlanStates.of(plan, log), log, today())
    }

    fun post(context: Context, advice: Advisor.Advice) {
        if (!allowed(context)) return
        ensureChannel(context)

        val open = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val text = buildString {
            append(advice.detail)
            advice.where?.let { append("\n").append(it) }
        }

        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(advice.headline)
            .setContentText(advice.detail)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            // Ongoing: it is a standing answer, not an event. Nothing about it is urgent and
            // nothing about it should ever make a sound.
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setShowWhen(false)
            .setSilent(true)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()

        // An explicit catch rather than runCatching: lint reads the one and not the other,
        // and the case is real -- notifications can be refused between the check above and
        // this call, and posting is never worth a crash.
        try {
            NotificationManagerCompat.from(context).notify(ID, notification)
        } catch (denied: SecurityException) {
            // Nothing to do and nothing to say: the line simply does not appear.
        }
    }

    fun cancel(context: Context) {
        runCatching { NotificationManagerCompat.from(context).cancel(ID) }
    }

    private fun allowed(context: Context): Boolean =
        Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED

    /**
     * One channel, at low importance.
     *
     * Low rather than default on purpose: it means no sound, no heads-up and no interruption
     * ever, which is the whole point. The user can still raise it in system settings if they
     * want to be nudged harder, which is their business and not this app's.
     */
    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService<NotificationManager>() ?: return
        if (manager.getNotificationChannel(CHANNEL) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, "What is next", NotificationManager.IMPORTANCE_LOW).apply {
                description = "A standing line in the shade: today's session, or the rest day " +
                    "and what follows it. Never makes a sound."
                setShowBadge(false)
                enableVibration(false)
            }
        )
    }

    /** Applied from the app, where the model already has the answer in hand. */
    fun apply(context: Context, model: AppModel) {
        if (!model.nudges.value) {
            cancel(context)
            return
        }
        val advice = model.advice.value
        if (advice == null || advice.kind == Advisor.Kind.NOTHING) {
            cancel(context)
        } else {
            post(context, advice)
        }
    }
}
