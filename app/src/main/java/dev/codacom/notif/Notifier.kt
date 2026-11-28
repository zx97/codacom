package dev.codacom.notif

import android.Manifest
import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import dev.codacom.MainActivity
import dev.codacom.R

/**
 * Local notifications for the two things that matter when the phone is away
 * from the keyboard: a finished turn, and an agent waiting for an answer.
 */
class Notifier(private val context: Context) {

    private val manager = NotificationManagerCompat.from(context)

    init {
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_TURNS, NotificationManagerCompat.IMPORTANCE_LOW)
                .setName(context.getString(R.string.channel_turns_name))
                .setDescription(context.getString(R.string.channel_turns_description))
                .build(),
        )
        manager.createNotificationChannel(
            NotificationChannelCompat.Builder(CHANNEL_ATTENTION, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.channel_attention_name))
                .setDescription(context.getString(R.string.channel_attention_description))
                .setVibrationEnabled(true)
                .build(),
        )
    }

    fun turnFinished(sessionId: String, sessionTitle: String, outcome: String) {
        post(
            id = turnId(sessionId),
            channel = CHANNEL_TURNS,
            title = outcome,
            text = sessionTitle,
            sessionId = sessionId,
        )
    }

    fun needsAttention(sessionId: String, title: String, text: String) {
        post(
            id = attentionId(sessionId),
            channel = CHANNEL_ATTENTION,
            title = title,
            text = text,
            sessionId = sessionId,
        )
    }

    /** Opening the app means the user is looking: clear the shade entries. */
    fun cancelAll() {
        runCatching { manager.cancelAll() }
    }

    fun cancelFor(sessionId: String) {
        manager.cancel(turnId(sessionId))
        manager.cancel(attentionId(sessionId))
    }

    // The POST_NOTIFICATIONS runtime permission is checked in allowed() just
    // below; lint cannot follow that call.
    @SuppressLint("MissingPermission")
    private fun post(id: Int, channel: String, title: String, text: String, sessionId: String) {
        if (!allowed()) return
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            putExtra(EXTRA_SESSION_ID, sessionId)
        }
        val pending = PendingIntent.getActivity(
            context,
            id,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val notification = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(pending)
            .setAutoCancel(true)
            .setOnlyAlertOnce(false)
            .build()
        runCatching { manager.notify(id, notification) }
    }

    private fun allowed(): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) return false
        }
        return manager.areNotificationsEnabled()
    }

    companion object {
        const val EXTRA_SESSION_ID = "dev.codacom.extra.SESSION_ID"
        private const val CHANNEL_TURNS = "turns"
        private const val CHANNEL_ATTENTION = "attention"

        private fun turnId(sessionId: String): Int = sessionId.hashCode() * 31 + 1
        private fun attentionId(sessionId: String): Int = sessionId.hashCode() * 31 + 2
    }
}
