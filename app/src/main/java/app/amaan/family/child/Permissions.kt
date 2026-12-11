package app.amaan.family.child

import android.Manifest
import android.annotation.SuppressLint
import android.app.AppOpsManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.os.Process
import android.provider.Settings
import androidx.core.content.ContextCompat
import app.amaan.family.R

object Permissions {

    fun overlay(ctx: Context) = Settings.canDrawOverlays(ctx)

    fun usage(ctx: Context): Boolean {
        val ops = ctx.getSystemService(AppOpsManager::class.java)
        val mode = if (Build.VERSION.SDK_INT >= 29)
            ops.unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        else @Suppress("DEPRECATION")
            ops.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), ctx.packageName)
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun admin(ctx: Context) = DeviceOwner.dpm(ctx).isAdminActive(DeviceOwner.admin(ctx))

    fun notifications(ctx: Context) = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
        PackageManager.PERMISSION_GRANTED

    fun battery(ctx: Context) =
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

    /** The two permissions without which protection cannot work at all. */
    fun essentialOk(ctx: Context) = overlay(ctx) && usage(ctx)

    fun overlayIntent(ctx: Context) =
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:${ctx.packageName}"))

    fun usageIntent(ctx: Context): Intent {
        val i = Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)
        if (Build.VERSION.SDK_INT >= 29) i.data = Uri.parse("package:${ctx.packageName}")
        return i
    }

    fun adminIntent(ctx: Context) = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
        putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, DeviceOwner.admin(ctx))
        putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, ctx.getString(R.string.perm_admin_desc))
    }

    @SuppressLint("BatteryLife")
    fun batteryIntent(ctx: Context) =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${ctx.packageName}"))
}

object DeviceOwner {
    fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)!!
    fun admin(ctx: Context) = ComponentName(ctx, AdminReceiver::class.java)
    fun isOwner(ctx: Context) = dpm(ctx).isDeviceOwnerApp(ctx.packageName)

    fun adbCommand(ctx: Context) =
        "adb shell dpm set-device-owner ${ctx.packageName}/${AdminReceiver::class.java.name}"

    private val restrictions = listOf(
        android.os.UserManager.DISALLOW_SAFE_BOOT,
        android.os.UserManager.DISALLOW_FACTORY_RESET,
        android.os.UserManager.DISALLOW_ADD_USER,
    )

    /** Called regularly; only does something when Amaan is the device owner. */
    fun applyPolicies(ctx: Context) {
        if (!isOwner(ctx)) return
        val d = dpm(ctx)
        val a = admin(ctx)
        runCatching { d.setUninstallBlocked(a, ctx.packageName, true) }
        restrictions.forEach { runCatching { d.addUserRestriction(a, it) } }
        if (Build.VERSION.SDK_INT >= 33) runCatching {
            d.setPermissionGrantState(
                a, ctx.packageName, Manifest.permission.POST_NOTIFICATIONS,
                DevicePolicyManager.PERMISSION_GRANT_STATE_GRANTED
            )
        }
        // Keep the free Tailscale VPN always on (if installed) so remote control keeps working.
        if (isInstalled(ctx, TAILSCALE)) runCatching { d.setAlwaysOnVpnPackage(a, TAILSCALE, false) }
    }

    /** Removes every restriction so the app can be uninstalled normally. Requires the parent PIN in the UI. */
    fun releaseAll(ctx: Context) {
        val d = dpm(ctx)
        val a = admin(ctx)
        if (isOwner(ctx)) {
            runCatching { d.setUninstallBlocked(a, ctx.packageName, false) }
            restrictions.forEach { runCatching { d.clearUserRestriction(a, it) } }
            runCatching { if (d.alwaysOnVpnPackage(a) == TAILSCALE) d.setAlwaysOnVpnPackage(a, null, false) }
            @Suppress("DEPRECATION")
            runCatching { d.clearDeviceOwnerApp(ctx.packageName) }
        }
        if (d.isAdminActive(a)) runCatching { d.removeActiveAdmin(a) }
    }

    private const val TAILSCALE = "com.tailscale.ipn"

    private fun isInstalled(ctx: Context, pkg: String) =
        runCatching { ctx.packageManager.getPackageInfo(pkg, 0); true }.getOrDefault(false)

    private fun DevicePolicyManager.alwaysOnVpnPackage(a: ComponentName) = getAlwaysOnVpnPackage(a)
}
