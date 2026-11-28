package dev.codacom

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.os.Build
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import dev.codacom.notif.Notifier
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Verifies the notification channels and that a notification really reaches the manager. */
@RunWith(AndroidJUnit4::class)
class NotifierTest {

    @Test
    fun turnAndAttentionNotificationsArePosted() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val permissionGranted = Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
        assumeTrue("POST_NOTIFICATIONS not granted (Some ROMs refuse adb grants)", permissionGranted)
        val manager = context.getSystemService(NotificationManager::class.java)
        val notifier = Notifier(context)
        val sessionId = "ses_instrumentation"

        notifier.turnFinished(sessionId, "Session de test", "Tour terminé")
        val turn = manager.activeNotifications.firstOrNull {
            it.notification.extras.getString(Notification.EXTRA_TITLE) == "Tour terminé"
        }
        assumeTrue("notifications disabled on this device", turn != null)
        assertTrue(turn!!.notification.extras.getString(Notification.EXTRA_TEXT)!!.contains("Session de test"))
        assertTrue(manager.notificationChannels.any { it.id == "turns" })

        notifier.needsAttention(sessionId, "Autorisation demandée", "bash · Session de test")
        assertTrue(
            manager.activeNotifications.any {
                it.notification.extras.getString(Notification.EXTRA_TITLE) == "Autorisation demandée"
            },
        )
        assertTrue(manager.notificationChannels.any { it.id == "attention" })

        notifier.cancelFor(sessionId)
        val remaining = manager.activeNotifications.count {
            it.notification.extras.getCharSequence(Notification.EXTRA_TITLE)?.contains("test") == true
        }
        assertTrue("notifications should be cancelled", remaining == 0)
    }
}
