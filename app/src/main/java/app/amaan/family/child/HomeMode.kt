package app.amaan.family.child

import android.app.role.RoleManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import app.amaan.family.ui.HomeActivity

/**
 * "Child home screen": Amaan becomes the phone's home screen and shows only the allowed apps,
 * so blocked apps disappear from the child's phone (like Family Link), without a computer.
 * Bonus: Android never kills the home screen app, so Amaan keeps running in the background.
 */
object HomeMode {
    private fun component(ctx: Context) = ComponentName(ctx, HomeActivity::class.java)

    fun isOn(ctx: Context) = ctx.packageManager.getComponentEnabledSetting(component(ctx)) ==
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    /** True when pressing the home button really opens Amaan's child screen. */
    fun isDefault(ctx: Context): Boolean {
        val r = ctx.packageManager.resolveActivity(
            Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY
        )
        return r?.activityInfo?.packageName == ctx.packageName
    }

    /** Turns the mode on and returns the screen where the child's phone confirms "Amaan" as its home app (or null). */
    fun enable(ctx: Context): Intent? {
        ctx.packageManager.setComponentEnabledSetting(
            component(ctx), PackageManager.COMPONENT_ENABLED_STATE_ENABLED, PackageManager.DONT_KILL_APP
        )
        if (DeviceOwner.isOwner(ctx)) { // maximum protection: set it as home, and the child cannot change it
            forceAsHome(ctx)
            return null
        }
        if (isDefault(ctx)) return null
        if (Build.VERSION.SDK_INT >= 29) {
            val rm = ctx.getSystemService(RoleManager::class.java)
            if (rm.isRoleAvailable(RoleManager.ROLE_HOME) && !rm.isRoleHeld(RoleManager.ROLE_HOME))
                return rm.createRequestRoleIntent(RoleManager.ROLE_HOME)
        }
        return Intent(Settings.ACTION_HOME_SETTINGS)
    }

    fun forceAsHome(ctx: Context) {
        if (!DeviceOwner.isOwner(ctx) || !isOn(ctx)) return
        val f = IntentFilter(Intent.ACTION_MAIN).apply {
            addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT)
        }
        runCatching {
            DeviceOwner.dpm(ctx).addPersistentPreferredActivity(DeviceOwner.admin(ctx), f, component(ctx))
        }
    }

    fun disable(ctx: Context) {
        if (DeviceOwner.isOwner(ctx)) runCatching {
            DeviceOwner.dpm(ctx).clearPackagePersistentPreferredActivities(DeviceOwner.admin(ctx), ctx.packageName)
        }
        ctx.packageManager.setComponentEnabledSetting(
            component(ctx), PackageManager.COMPONENT_ENABLED_STATE_DISABLED, PackageManager.DONT_KILL_APP
        )
    }

    /** Settings is locked while the child screen is on (otherwise the child could switch it off from there). */
    val settingsPackages = setOf("com.android.settings", "com.coloros.settings", "com.oplus.settings",
        "com.miui.securitycenter", "com.coloros.safecenter", "com.oplus.safecenter", "com.oplus.battery",
        "com.samsung.android.lool")

    @Suppress("unused") private val keepDpm = DevicePolicyManager::class
}
