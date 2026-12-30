package app.amaan.family.child

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.telecom.TelecomManager
import android.widget.Toast
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import app.amaan.family.R
import app.amaan.family.core.LockReason
import app.amaan.family.core.Prefs
import app.amaan.family.core.Proto
import app.amaan.family.core.Updater
import app.amaan.family.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Runs all the time on the child's phone: enforces the rules, shows the lock screen,
 * and runs the local server that receives the parent's commands.
 */
class GuardService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var server: ChildServer? = null
    private lateinit var overlay: LockOverlay
    private lateinit var fg: UsageReader.ForegroundTracker
    private var ignored: Set<String> = emptySet()
    private var usedMin = 0
    private var lastUsageAt = 0L
    private var lastBlockedToast = 0L
    private var loop: Job? = null
    private var nsdListener: NsdManager.RegistrationListener? = null
    private var lastNotifText = ""
    private var lastReason = LockReason.NONE
    private var lastBlocked: Set<String>? = null
    private var relay: RelayListener? = null
    @Volatile private var burstUntil = 0L
    private var wifiLock: android.net.wifi.WifiManager.WifiLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    /** Called by the accessibility service the moment another app opens. */
    fun poke() { tick() }

    override fun onCreate() {
        super.onCreate()
        instance = this
        blockedNow = Prefs.rules.blockedApps
        Health.onServiceStart(this)
        createChannels(this)
        ServiceCompat.startForeground(
            this, NOTIF_ID, notification(getString(R.string.notif_guard_text)),
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )
        overlay = LockOverlay(this) { tick() }
        fg = UsageReader.ForegroundTracker(this)
        ignored = UsageReader.ignoredPackages(this)
        server = ChildServer(this) { lastUsageAt = 0; tick() }.also {
            runCatching { it.start(5_000, false) }
        }
        ChildApi.onRulesChanged = { lastUsageAt = 0; tick() }
        relay = RelayListener(this, scope).also { it.start() }
        registerNsd()
        DeviceOwner.applyPolicies(this)
        // Keep Wi-Fi awake while the screen is off so the parent's phone can still reach this phone.
        wifiLock = runCatching {
            @Suppress("DEPRECATION")
            getSystemService(android.net.wifi.WifiManager::class.java)
                .createWifiLock(android.net.wifi.WifiManager.WIFI_MODE_FULL_HIGH_PERF, "amaan:guard")
                .apply { setReferenceCounted(false); acquire() }
        }.getOrNull()
        Watchdog.schedule(this)
        loop = scope.launch {
            while (isActive) {
                tick()
                // Right after closing a blocked app, check more often (the child may keep tapping it).
                delay(if (System.currentTimeMillis() < burstUntil) 600 else 2_000)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_REFRESH) { lastUsageAt = 0; tick() }
        return START_STICKY
    }

    private fun tick() = scope.launch {
        val now = System.currentTimeMillis()
        val usageOk = Permissions.usage(this@GuardService)
        if (usageOk && now - lastUsageAt > 20_000) {
            usedMin = withContext(Dispatchers.Default) {
                (UsageReader.today(this@GuardService, ignored).totalMs / 60_000).toInt()
            }
            usedMinNow = usedMin
            lastUsageAt = now
        }
        val r = Prefs.rules
        if (r.blockedApps != lastBlocked) { // parent changed the list: hide / bring back apps
            lastBlocked = r.blockedApps
            withContext(Dispatchers.Default) { DeviceOwner.syncHiddenApps(this@GuardService, r.blockedApps) }
        }
        val reason = ChildCore.evaluate(r, usedMin, now)
        blockedNow = r.blockedApps
        lockedNow = reason != LockReason.NONE
        val fromUsage = if (usageOk) withContext(Dispatchers.Default) { fg.update() } else null
        // The accessibility service knows the front app instantly and without usage access.
        val current = if (GuardAccessibility.running && GuardAccessibility.foreground != null)
            GuardAccessibility.foreground else fromUsage
        Health.heartbeat(this@GuardService)

        if (reason != LockReason.NONE && lastReason == LockReason.NONE) screenOff()
        if (reason != lastReason) relay?.pushStatus() // e.g. daily limit reached: the parents see it at once
        lastReason = reason

        if (reason != LockReason.NONE) {
            // While locked, the only thing allowed is a phone call.
            val inCall = current != null && current in callPackages()
            val justTapped = overlay.hiddenForCall && now - overlay.hiddenAt < 6_000
            if (inCall || justTapped) overlay.hideForCall() else overlay.show(reason)
        } else {
            overlay.hide()
            if (current != null && current in r.blockedApps) blockApp()
            else if (current != null && current in HomeMode.settingsPackages && settingsLocked()) blockApp(R.string.settings_locked_toast)
        }

        if (Updater.enabled && Updater.dueForCheck(this@GuardService)) launch { checkForUpdate() }

        val remaining = ChildCore.remaining(r, usedMin)
        maybeWarn(remaining, reason)
        updateNotification(remaining, reason)
    }

    /** Device Owner phones update silently; others get a notification that opens Amaan. */
    private suspend fun checkForUpdate() {
        if (DeviceOwner.isOwner(this)) { Updater.autoUpdateIfOwner(this); return }
        val u = Updater.check() ?: return
        if (!Permissions.notifications(this)) return
        val pi = PendingIntent.getActivity(
            this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        val n = NotificationCompat.Builder(this, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.update_available, u.version))
            .setContentText(getString(R.string.update_child_hint))
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(UPDATE_ID, n) }
    }

    /** "Lock now" also switches the screen off, like pressing the power button. */
    private fun screenOff() {
        if (Permissions.admin(this)) runCatching { DeviceOwner.dpm(this).lockNow() }
    }

    /**
     * With the child screen on (and no maximum protection), Settings needs the parent PIN,
     * otherwise the child could switch the home screen back or force-stop Amaan.
     */
    private fun settingsLocked() =
        HomeMode.isOn(this) && !DeviceOwner.isOwner(this) && !app.amaan.family.ui.ChildSession.isOpen()

    fun blockedToast() {
        val now = System.currentTimeMillis()
        if (now - lastBlockedToast > 4_000) {
            lastBlockedToast = now
            Toast.makeText(this, R.string.blocked_app_toast, Toast.LENGTH_SHORT).show()
        }
    }

    private fun blockApp(msg: Int = R.string.blocked_app_toast) {
        burstUntil = System.currentTimeMillis() + 8_000
        startActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        val now = System.currentTimeMillis()
        if (now - lastBlockedToast > 4_000) {
            lastBlockedToast = now
            Toast.makeText(this, msg, Toast.LENGTH_SHORT).show()
        }
    }

    /** Dialer and in-call screens: calls (including incoming ones) always work, even when locked. */
    private fun callPackages(): Set<String> {
        val dialer = runCatching { getSystemService(TelecomManager::class.java).defaultDialerPackage }.getOrNull()
        return setOfNotNull(
            dialer, "com.android.incallui", "com.android.server.telecom", "com.android.dialer",
            "com.google.android.dialer", "com.samsung.android.incallui", "com.samsung.android.dialer",
        )
    }

    private fun maybeWarn(remaining: Int, reason: LockReason) {
        if (reason != LockReason.NONE || remaining !in 1..5) return
        val key = Prefs.today() + (if (remaining <= 1) "-1" else "-5")
        if (Prefs.lastWarnKey == key) return
        Prefs.lastWarnKey = key
        if (!Permissions.notifications(this)) return
        val n = NotificationCompat.Builder(this, CH_ALERTS)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.warn_title))
            .setContentText(getString(R.string.warn_text, remaining))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        runCatching { NotificationManagerCompat.from(this).notify(WARN_ID, n) }
    }

    private fun updateNotification(remaining: Int, reason: LockReason) {
        val text = if (reason == LockReason.NONE && remaining >= 0)
            getString(R.string.notif_remaining, remaining) else getString(R.string.notif_guard_text)
        if (text == lastNotifText) return
        lastNotifText = text
        runCatching { NotificationManagerCompat.from(this).notify(NOTIF_ID, notification(text)) }
    }

    private fun notification(text: String): Notification {
        val pi = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CH_GUARD)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.notif_guard_title))
            .setContentText(text)
            .setOngoing(true)
            .setContentIntent(pi)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .build()
    }

    /** Lets the parent's phone find this phone automatically on the same Wi-Fi. */
    private fun registerNsd() {
        val info = NsdServiceInfo().apply {
            serviceName = "Amaan-" + Prefs.deviceName.ifBlank { "child" }.take(40)
            serviceType = Proto.SERVICE_TYPE
            port = Proto.PORT
            setAttribute("id", Prefs.childId)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) {}
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        runCatching {
            getSystemService(NsdManager::class.java).registerService(info, NsdManager.PROTOCOL_DNS_SD, l)
            nsdListener = l
        }
    }

    /** The child swiped Amaan away from recent apps: start again right away. */
    override fun onTaskRemoved(rootIntent: Intent?) {
        Watchdog.restartSoon(this)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        runCatching { wifiLock?.release() }
        if (Prefs.role == Prefs.ROLE_CHILD && Prefs.childSetupDone) Watchdog.restartSoon(this)
        loop?.cancel()
        overlay.hide()
        server?.stop()
        relay?.stop()
        nsdListener?.let { runCatching { getSystemService(NsdManager::class.java).unregisterService(it) } }
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        /** Today's screen time, for the child home screen. */
        @Volatile var usedMinNow = 0
        @Volatile var instance: GuardService? = null
        /** Read by the accessibility service on every event, so kept ready here. */
        @Volatile var blockedNow: Set<String> = emptySet()
        @Volatile var lockedNow = false

        private const val NOTIF_ID = 1
        private const val WARN_ID = 2
        private const val UPDATE_ID = 3
        private const val CH_GUARD = "guard"
        private const val CH_ALERTS = "alerts"
        private const val ACTION_REFRESH = "refresh"

        fun createChannels(ctx: Context) {
            val nm = ctx.getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(
                NotificationChannel(CH_GUARD, ctx.getString(R.string.channel_guard), NotificationManager.IMPORTANCE_LOW)
            )
            nm.createNotificationChannel(
                NotificationChannel(CH_ALERTS, ctx.getString(R.string.channel_alerts), NotificationManager.IMPORTANCE_HIGH)
            )
        }

        fun start(ctx: Context) {
            if (Prefs.role != Prefs.ROLE_CHILD || !Prefs.childSetupDone) return
            val i = Intent(ctx, GuardService::class.java).setAction(ACTION_REFRESH)
            runCatching { ctx.startForegroundService(i) }
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, GuardService::class.java))
        }

        @Suppress("unused")
        fun isScreenOn(ctx: Context) = ctx.getSystemService(PowerManager::class.java).isInteractive
    }
}
