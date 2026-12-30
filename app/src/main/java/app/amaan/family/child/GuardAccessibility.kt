package app.amaan.family.child

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent

/**
 * "Always-on protection". Android itself keeps an accessibility service running, so phones that
 * freeze apps in the background (Realme/OPPO, Xiaomi, ...) can't stop Amaan anymore.
 * It also tells Amaan instantly which app was opened, so blocked apps close at once.
 * It reads nothing on the screen: only the name of the app that comes to the front.
 */
class GuardAccessibility : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        running = true
        runCatching { GuardService.blockedNow = app.amaan.family.core.Prefs.rules.blockedApps }
        GuardService.start(this)
    }

    private var lastHomeAt = 0L

    override fun onAccessibilityEvent(e: AccessibilityEvent?) {
        e ?: return
        val pkg = e.packageName?.toString() ?: return
        // A blocked app shows anything at all (even when tapped again and again): straight back to Home.
        if (pkg in GuardService.blockedNow && !GuardService.lockedNow) {
            val now = System.currentTimeMillis()
            if (now - lastHomeAt > 300) {
                lastHomeAt = now
                performGlobalAction(GLOBAL_ACTION_HOME)
                GuardService.instance?.blockedToast()
            }
            return
        }
        if (e.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        if (pkg == "com.android.systemui") return // notification shade, volume panel...
        if (pkg == keyboardPackage()) return // the keyboard popping up is not "another app"
        foreground = pkg
        foregroundAt = System.currentTimeMillis()
        val g = GuardService.instance
        if (g == null) GuardService.start(this) else g.poke()
    }

    private fun keyboardPackage(): String? = runCatching {
        Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
    }.getOrNull()

    override fun onInterrupt() {}

    override fun onDestroy() {
        running = false
        super.onDestroy()
    }

    companion object {
        @Volatile var running = false
        @Volatile var foreground: String? = null
        @Volatile var foregroundAt = 0L

        fun enabled(ctx: Context): Boolean {
            val me = ComponentName(ctx, GuardAccessibility::class.java).flattenToString()
            val list = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: ""
            return list.split(':').any { it.equals(me, ignoreCase = true) }
        }
    }
}
