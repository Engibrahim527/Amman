package app.amaan.family.child

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.os.SystemClock

/**
 * Brings the protection service back if the system (or the child) stops it:
 * a check every ~10 minutes, plus a quick restart after the app is swiped away.
 */
object Watchdog {
    private const val EVERY_MS = 10 * 60_000L

    private fun pending(ctx: Context, code: Int) = PendingIntent.getBroadcast(
        ctx, code, Intent(ctx, WatchdogReceiver::class.java),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
    )

    fun schedule(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        runCatching {
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + EVERY_MS, pending(ctx, 10)
            )
        }
    }

    fun restartSoon(ctx: Context) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        runCatching {
            am.setAndAllowWhileIdle(
                AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 3_000, pending(ctx, 11)
            )
        }
    }
}

class WatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        GuardService.start(context)
        Watchdog.schedule(context)
    }
}
