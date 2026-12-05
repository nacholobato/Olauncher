package app.olauncher.tracking

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

data class NotificationEntry(
    val id: Long,
    val timestamp: Long,
    val packageName: String,
    val appLabel: String,
    val title: String?,
    val text: String?,
    val category: String?,
    val isGroupSummary: Boolean,
    val dismissed: Boolean,
)

data class AppCount(val packageName: String, val appLabel: String, val count: Int)

/**
 * Local log of every notification posted on the device.
 * Plain SQLite (no Room) to avoid adding an annotation processor to the build.
 * Data never leaves the phone.
 */
class NotificationDb private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, DB_NAME, null, DB_VERSION) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE $T (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                ts INTEGER NOT NULL,
                pkg TEXT NOT NULL,
                label TEXT NOT NULL,
                title TEXT,
                body TEXT,
                category TEXT,
                group_summary INTEGER NOT NULL DEFAULT 0,
                dismissed INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_ts ON $T(ts)")
        db.execSQL("CREATE INDEX idx_pkg_ts ON $T(pkg, ts)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Nothing yet. Add migrations here when the schema changes.
    }

    fun insert(
        timestamp: Long,
        pkg: String,
        label: String,
        title: String?,
        body: String?,
        category: String?,
        groupSummary: Boolean,
        dismissed: Boolean = false,
    ): Long {
        val values = ContentValues().apply {
            put("ts", timestamp)
            put("pkg", pkg)
            put("label", label)
            put("title", title)
            put("body", body)
            put("category", category)
            put("group_summary", if (groupSummary) 1 else 0)
            put("dismissed", if (dismissed) 1 else 0)
        }
        return writableDatabase.insert(T, null, values)
    }

    fun recent(limit: Int = 200, pkg: String? = null): List<NotificationEntry> {
        val out = ArrayList<NotificationEntry>()
        val (where, args) = if (pkg != null) "pkg = ?" to arrayOf(pkg) else null to null
        readableDatabase.query(T, null, where, args, null, null, "ts DESC", limit.toString()).use { c ->
            while (c.moveToNext()) {
                out += NotificationEntry(
                    id = c.getLong(c.getColumnIndexOrThrow("id")),
                    timestamp = c.getLong(c.getColumnIndexOrThrow("ts")),
                    packageName = c.getString(c.getColumnIndexOrThrow("pkg")),
                    appLabel = c.getString(c.getColumnIndexOrThrow("label")),
                    title = c.getString(c.getColumnIndexOrThrow("title")),
                    text = c.getString(c.getColumnIndexOrThrow("body")),
                    category = c.getString(c.getColumnIndexOrThrow("category")),
                    isGroupSummary = c.getInt(c.getColumnIndexOrThrow("group_summary")) == 1,
                    dismissed = c.getInt(c.getColumnIndexOrThrow("dismissed")) == 1,
                )
            }
        }
        return out
    }

    /** Notifications per app since [sinceMillis], most noisy first. Group summaries are not counted. */
    fun countsByApp(sinceMillis: Long): List<AppCount> {
        val out = ArrayList<AppCount>()
        readableDatabase.rawQuery(
            "SELECT pkg, label, COUNT(*) AS n FROM $T WHERE ts >= ? AND group_summary = 0 GROUP BY pkg ORDER BY n DESC",
            arrayOf(sinceMillis.toString())
        ).use { c ->
            while (c.moveToNext()) out += AppCount(c.getString(0), c.getString(1), c.getInt(2))
        }
        return out
    }

    fun deleteOlderThan(millis: Long) {
        writableDatabase.delete(T, "ts < ?", arrayOf(millis.toString()))
    }

    fun clear() {
        writableDatabase.delete(T, null, null)
    }

    companion object {
        private const val DB_NAME = "tracking.db"
        private const val DB_VERSION = 1
        private const val T = "notifications"

        @Volatile
        private var instance: NotificationDb? = null

        fun get(context: Context): NotificationDb =
            instance ?: synchronized(this) {
                instance ?: NotificationDb(context).also { instance = it }
            }
    }
}
