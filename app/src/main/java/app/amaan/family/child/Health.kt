package app.amaan.family.child

import android.content.Context
import android.os.SystemClock

/**
 * Notices when the phone stopped Amaan in the background (some phones do this to "save battery").
 * Amaan writes a heartbeat while it runs; when it starts again in a phone that was NOT restarted,
 * the time since the last heartbeat is how long protection was off.
 */
object Health {
    data class Stop(val at: Long, val minutes: Int)

    private fun sp(ctx: Context) = ctx.getSharedPreferences("amaan_health", Context.MODE_PRIVATE)
    private var lastWrite = 0L

    fun heartbeat(ctx: Context) {
        val now = System.currentTimeMillis()
        if (now - lastWrite < 15_000) return
        lastWrite = now
        sp(ctx).edit().putLong("beat", now).apply()
    }

    fun onServiceStart(ctx: Context) {
        val now = System.currentTimeMillis()
        val last = sp(ctx).getLong("beat", 0)
        val bootAt = now - SystemClock.elapsedRealtime()
        val gap = now - last
        // Not the first run, not a phone restart, and off for more than 2 minutes => it was stopped.
        if (last > 0 && last > bootAt + 60_000 && gap > 2 * 60_000) {
            val list = stops(ctx) + Stop(last, (gap / 60_000).toInt())
            sp(ctx).edit().putString("stops", list.takeLast(20).joinToString(";") { "${it.at},${it.minutes}" }).apply()
        }
        lastWrite = now
        sp(ctx).edit().putLong("beat", now).apply()
    }

    fun stops(ctx: Context): List<Stop> =
        (sp(ctx).getString("stops", "") ?: "").split(';').mapNotNull {
            val p = it.split(','); if (p.size != 2) null else runCatching { Stop(p[0].toLong(), p[1].toInt()) }.getOrNull()
        }

    /** Stops in the last 3 days. */
    fun recentStops(ctx: Context): List<Stop> {
        val since = System.currentTimeMillis() - 3 * 24 * 3_600_000L
        return stops(ctx).filter { it.at > since }
    }

    fun clear(ctx: Context) = sp(ctx).edit().remove("stops").apply()
}
