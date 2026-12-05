package app.olauncher.tracking

import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.provider.Settings
import android.text.format.DateUtils
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import java.util.Calendar
import java.util.concurrent.Executors

/**
 * Minimal viewer: today's notification count per app + the latest entries.
 * Built programmatically so it needs no new layout/string resources.
 */
class NotificationLogActivity : AppCompatActivity() {

    private lateinit var content: LinearLayout
    private val io = Executors.newSingleThreadExecutor()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val dp = resources.displayMetrics.density
        val pad = (16 * dp).toInt()

        content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad, pad, pad)
        }
        val scroll = ScrollView(this).apply { addView(content) }
        setContentView(scroll)
        ViewCompat.setOnApplyWindowInsetsListener(scroll) { v, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, bars.top, 0, bars.bottom)
            insets
        }
    }

    override fun onResume() {
        super.onResume()
        render()
    }

    override fun onDestroy() {
        io.shutdown()
        super.onDestroy()
    }

    private fun render() {
        content.removeAllViews()
        val dp = resources.displayMetrics.density

        content.addView(text("Notification log", 22f, bold = true))

        if (!NotificationTrackerService.isEnabled(this)) {
            content.addView(text("Notification access is OFF. Enable it for this app to start logging.", 14f))
            content.addView(Button(this).apply {
                text = "Open notification access settings"
                setOnClickListener { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
            })
        }

        val startOfToday = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }.timeInMillis

        io.execute {
            val db = NotificationDb.get(applicationContext)
            val counts = db.countsByApp(startOfToday)
            val recent = db.recent(100)
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                content.addView(text("Today, by app", 16f, bold = true, top = (16 * dp).toInt()))
                if (counts.isEmpty()) content.addView(text("Nothing yet.", 14f))
                counts.forEach { content.addView(text("${it.count}  ·  ${it.appLabel}", 14f)) }

                content.addView(text("Latest", 16f, bold = true, top = (16 * dp).toInt()))
                recent.filter { !it.isGroupSummary }.forEach { e ->
                    val whenStr = DateUtils.getRelativeTimeSpanString(
                        e.timestamp, System.currentTimeMillis(), DateUtils.MINUTE_IN_MILLIS
                    )
                    content.addView(
                        text("${e.appLabel} · $whenStr\n${e.title.orEmpty()}\n${e.text.orEmpty()}", 13f, top = (8 * dp).toInt())
                    )
                }

                content.addView(Button(this).apply {
                    text = "Clear log"
                    setOnClickListener { io.execute { db.clear(); runOnUiThread { render() } } }
                })
            }
        }
    }

    private fun text(s: String, sp: Float, bold: Boolean = false, top: Int = 0) = TextView(this).apply {
        this.text = s
        textSize = sp
        if (bold) setTypeface(typeface, Typeface.BOLD)
        gravity = Gravity.START
        visibility = View.VISIBLE
        setPadding(0, top, 0, 0)
    }
}
