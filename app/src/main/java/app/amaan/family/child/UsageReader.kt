package app.amaan.family.child

import android.app.usage.UsageEvents
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import java.util.Calendar

data class UsageSnapshot(val totalMs: Long, val perApp: Map<String, Long>)

/**
 * Measures today's screen time from the system's usage events.
 * Time spent in Amaan itself and in the home screen (launcher) is not counted.
 */
object UsageReader {
    private const val RESUMED = 1   // UsageEvents.Event.ACTIVITY_RESUMED / MOVE_TO_FOREGROUND
    private const val PAUSED = 2    // ACTIVITY_PAUSED / MOVE_TO_BACKGROUND
    private const val STOPPED = 23  // ACTIVITY_STOPPED (API 29)
    private const val SCREEN_OFF = 16
    private const val KEYGUARD_SHOWN = 17
    private const val SHUTDOWN = 26

    fun startOfDay(): Long = Calendar.getInstance().apply {
        set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0)
        set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
    }.timeInMillis

    fun ignoredPackages(ctx: Context): Set<String> {
        val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val launchers = ctx.packageManager
            .queryIntentActivities(home, PackageManager.MATCH_ALL)
            .map { it.activityInfo.packageName }
        return (launchers + ctx.packageName + "com.android.systemui").toSet()
    }

    fun today(ctx: Context, ignored: Set<String>): UsageSnapshot {
        val usm = ctx.getSystemService(UsageStatsManager::class.java)
        val start = startOfDay()
        val now = System.currentTimeMillis()
        val events = usm.queryEvents(start, now)
        val e = UsageEvents.Event()
        val perApp = HashMap<String, Long>()
        val open = HashMap<String, Long>() // pkg -> resumed at
        val seen = HashSet<String>()

        fun close(pkg: String, at: Long) {
            val from = open.remove(pkg) ?: (if (pkg !in seen) start else return)
            if (pkg !in ignored) perApp[pkg] = (perApp[pkg] ?: 0) + (at - from).coerceAtLeast(0)
        }

        while (events.hasNextEvent()) {
            events.getNextEvent(e)
            val pkg = e.packageName ?: continue
            when (e.eventType) {
                RESUMED -> { open.keys.toList().forEach { if (it != pkg) close(it, e.timeStamp) }; open[pkg] = e.timeStamp }
                PAUSED, STOPPED -> close(pkg, e.timeStamp)
                SCREEN_OFF, KEYGUARD_SHOWN, SHUTDOWN -> open.keys.toList().forEach { close(it, e.timeStamp) }
            }
            seen += pkg
        }
        open.keys.toList().forEach { close(it, now) }
        return UsageSnapshot(perApp.values.sum(), perApp)
    }

    /** Tracks which app is currently on screen, reading only new events each call. */
    class ForegroundTracker(private val ctx: Context) {
        private var since = System.currentTimeMillis() - 60 * 60_000
        var current: String? = null
            private set

        fun update(): String? {
            val usm = ctx.getSystemService(UsageStatsManager::class.java)
            val now = System.currentTimeMillis()
            val events = usm.queryEvents(since, now)
            val e = UsageEvents.Event()
            while (events.hasNextEvent()) {
                events.getNextEvent(e)
                when (e.eventType) {
                    RESUMED -> current = e.packageName
                    PAUSED, STOPPED -> if (e.packageName == current) current = null
                    SCREEN_OFF -> current = null
                }
                since = maxOf(since, e.timeStamp + 1)
            }
            return current
        }
    }
}
