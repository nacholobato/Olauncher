package app.olauncher.tracking

import android.app.Notification
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.Executors

/**
 * Step 2: only OBSERVES and logs. It never cancels or alters notifications yet.
 * Step 3 will add the filtering decision in [onNotificationPosted].
 */
class NotificationTrackerService : NotificationListenerService() {

    // SQLite writes off the main thread; single thread keeps ordering.
    private val io = Executors.newSingleThreadExecutor()

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        // Ignore ourselves and persistent/ongoing notifications (music players, VPN, etc.)
        if (sbn.packageName == packageName) return
        val n = sbn.notification ?: return
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return

        val extras = n.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()
        val body = (extras.getCharSequence(Notification.EXTRA_BIG_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_TEXT))?.toString()
        val isSummary = n.flags and Notification.FLAG_GROUP_SUMMARY != 0
        val label = appLabel(sbn.packageName)
        val ts = sbn.postTime
        val category = n.category
        val pkg = sbn.packageName

        io.execute {
            try {
                val db = NotificationDb.get(applicationContext)
                db.insert(ts, pkg, label, title, body, category, isSummary)
                // Keep the DB bounded: retain 90 days.
                db.deleteOlderThan(System.currentTimeMillis() - RETENTION_MS)
            } catch (_: Exception) {
                // Never crash the listener because of logging.
            }
        }
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun appLabel(pkg: String): String = try {
        val info = packageManager.getApplicationInfo(pkg, 0)
        packageManager.getApplicationLabel(info).toString()
    } catch (_: PackageManager.NameNotFoundException) {
        pkg
    }

    companion object {
        private const val RETENTION_MS = 90L * 24 * 60 * 60 * 1000

        fun isEnabled(context: Context): Boolean {
            val flat = Settings.Secure.getString(context.contentResolver, "enabled_notification_listeners")
                ?: return false
            val me = ComponentName(context, NotificationTrackerService::class.java)
            return flat.split(":").any { ComponentName.unflattenFromString(it) == me }
        }
    }
}
