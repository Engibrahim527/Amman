package app.amaan.family.child

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.BatteryManager
import app.amaan.family.core.AppInfo
import app.amaan.family.core.AppUsage
import app.amaan.family.core.ChildStatus
import app.amaan.family.core.Command
import app.amaan.family.core.LockReason
import app.amaan.family.core.Prefs
import app.amaan.family.core.Rules
import java.net.Inet4Address
import java.net.NetworkInterface
import java.util.Calendar

/** Pure rule logic plus status reporting for the child's phone. */
object ChildCore {
    const val UNLOCK_PAUSE_MIN = 60
    const val PIN_UNLOCK_PAUSE_MIN = 30

    fun bonusToday(r: Rules) = if (r.bonusDay == Prefs.today()) r.bonusMin else 0

    fun inBedtime(r: Rules, minuteOfDay: Int): Boolean {
        if (!r.bedtimeEnabled || r.bedStart == r.bedEnd) return false
        return if (r.bedStart < r.bedEnd) minuteOfDay in r.bedStart until r.bedEnd
        else minuteOfDay >= r.bedStart || minuteOfDay < r.bedEnd // crosses midnight
    }

    fun nowMinuteOfDay(): Int = Calendar.getInstance().let {
        it.get(Calendar.HOUR_OF_DAY) * 60 + it.get(Calendar.MINUTE)
    }

    /** Remaining minutes today, or -1 if there is no limit. */
    fun remaining(r: Rules, usedMin: Int): Int =
        if (r.dailyLimitMin <= 0) -1 else (r.dailyLimitMin + bonusToday(r) - usedMin).coerceAtLeast(0)

    fun evaluate(r: Rules, usedMin: Int, now: Long = System.currentTimeMillis()): LockReason {
        if (r.manualLock) return LockReason.MANUAL
        if (now < r.overrideUntil) return LockReason.NONE
        if (inBedtime(r, nowMinuteOfDay())) return LockReason.BEDTIME
        if (remaining(r, usedMin) == 0) return LockReason.LIMIT
        return LockReason.NONE
    }

    fun apply(cmd: Command): Rules = Prefs.updateRules { r ->
        val now = System.currentTimeMillis()
        when (cmd.type) {
            Command.LOCK -> r.copy(manualLock = true, overrideUntil = 0)
            Command.UNLOCK -> r.copy(
                manualLock = false,
                overrideUntil = now + (if (cmd.minutes > 0) cmd.minutes else UNLOCK_PAUSE_MIN) * 60_000L
            )
            Command.BONUS -> r.copy(bonusMin = bonusToday(r) + cmd.minutes.coerceIn(0, 600), bonusDay = Prefs.today())
            Command.SET_RULES -> r.copy(
                dailyLimitMin = cmd.dailyLimitMin?.coerceIn(0, 24 * 60) ?: r.dailyLimitMin,
                bedtimeEnabled = cmd.bedtimeEnabled ?: r.bedtimeEnabled,
                bedStart = cmd.bedStart?.coerceIn(0, 1439) ?: r.bedStart,
                bedEnd = cmd.bedEnd?.coerceIn(0, 1439) ?: r.bedEnd,
                blockedApps = cmd.blockedApps ?: r.blockedApps,
            )
            else -> r
        }
    }

    /** Parent typed the PIN on the child's lock screen. */
    fun pinUnlock() = apply(Command(Command.UNLOCK, minutes = PIN_UNLOCK_PAUSE_MIN))

    fun status(ctx: Context): ChildStatus {
        val r = Prefs.rules
        val snap = if (Permissions.usage(ctx))
            UsageReader.today(ctx, UsageReader.ignoredPackages(ctx)) else UsageSnapshot(0, emptyMap())
        val used = (snap.totalMs / 60_000).toInt()
        val pm = ctx.packageManager
        val top = snap.perApp.entries.sortedByDescending { it.value }.take(8)
            .filter { it.value >= 60_000 }
            .map { AppUsage(it.key, label(pm, it.key), (it.value / 60_000).toInt()) }
        return ChildStatus(
            deviceName = Prefs.deviceName,
            reason = evaluate(r, used),
            usedMin = used,
            remainingMin = remaining(r, used),
            rules = r,
            topApps = top,
            battery = ctx.getSystemService(BatteryManager::class.java)
                .getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY),
            deviceOwner = DeviceOwner.isOwner(ctx),
            adminActive = Permissions.admin(ctx),
            overlayOk = Permissions.overlay(ctx),
            usageOk = Permissions.usage(ctx),
            addresses = addresses(),
            time = System.currentTimeMillis(),
            homeMode = HomeMode.isOn(ctx) && HomeMode.isDefault(ctx),
            alwaysOn = GuardAccessibility.enabled(ctx),
            stoppedTimes = Health.recentStops(ctx).size,
            version = app.amaan.family.BuildConfig.VERSION_NAME,
        )
    }

    fun installedApps(ctx: Context): List<AppInfo> {
        val pm = ctx.packageManager
        val ignored = UsageReader.ignoredPackages(ctx)
        val i = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val visible = pm.queryIntentActivities(i, 0).map { it.activityInfo.packageName }
        // Hidden (blocked) apps are no longer "launchable", but the parent must still see them to unblock.
        val hidden = DeviceOwner.hiddenApps(ctx) + Prefs.rules.blockedApps
        return (visible + hidden)
            .distinct()
            .filter { it !in ignored }
            .map { AppInfo(it, label(pm, it)) }
            .sortedBy { it.name.lowercase() }
    }

    private fun label(pm: PackageManager, pkg: String) = runCatching {
        // MATCH_UNINSTALLED_PACKAGES also finds apps that are hidden right now.
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, PackageManager.MATCH_UNINSTALLED_PACKAGES)).toString()
    }.getOrDefault(pkg)

    /** IPv4 addresses of this phone: Wi-Fi (192.168.x.x…) and Tailscale (100.x.x.x). */
    fun addresses(): List<String> = runCatching {
        NetworkInterface.getNetworkInterfaces().toList()
            .filter { it.isUp && !it.isLoopback }
            .flatMap { it.inetAddresses.toList() }
            .filterIsInstance<Inet4Address>()
            .map { it.hostAddress ?: "" }
            .filter { it.isNotEmpty() }
    }.getOrDefault(emptyList())
}
