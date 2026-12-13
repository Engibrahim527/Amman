package app.amaan.family.child

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

/**
 * Some phone makers (Realme/Oppo/OnePlus, Xiaomi, Vivo, Huawei, Samsung...) stop background apps
 * unless "Auto-start" / "Allow background activity" is turned on in their own settings.
 */
object AutoStart {
    private val brand get() = (Build.MANUFACTURER + " " + Build.BRAND).lowercase()

    private val known = listOf("oppo", "realme", "oneplus", "xiaomi", "redmi", "poco", "vivo", "iqoo",
        "huawei", "honor", "samsung", "tecno", "infinix", "itel", "meizu", "asus", "lenovo", "letv")

    /** True on phones that are known to kill background apps. */
    val needed get() = known.any { brand.contains(it) }

    private val screens = listOf(
        // Realme / Oppo / OnePlus (ColorOS)
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
        ComponentName("com.coloros.safecenter", "com.coloros.safecenter.startupapp.StartupAppListActivity"),
        ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
        ComponentName("com.oplus.safecenter", "com.oplus.safecenter.startupapp.StartupAppListActivity"),
        // Xiaomi / Redmi / POCO
        ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
        // Vivo / iQOO
        ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
        ComponentName("com.iqoo.secure", "com.iqoo.secure.ui.phoneoptimize.BgStartUpManager"),
        // Huawei / Honor
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.optimize.process.ProtectActivity"),
        // Samsung
        ComponentName("com.samsung.android.lool", "com.samsung.android.sm.battery.ui.BatteryActivity"),
        // Asus
        ComponentName("com.asus.mobilemanager", "com.asus.mobilemanager.autostart.AutoStartActivity"),
    )

    /** Opens the maker's auto-start screen, or Amaan's own app settings as a fallback. */
    fun open(ctx: Context) {
        for (c in screens) {
            val i = Intent().setComponent(c).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            if (runCatching { ctx.startActivity(i); true }.getOrDefault(false)) return
        }
        runCatching {
            ctx.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    private const val KEY = "autostart_done"
    fun markedDone(ctx: Context) = ctx.getSharedPreferences("amaan", Context.MODE_PRIVATE).getBoolean(KEY, false)
    fun markDone(ctx: Context) = ctx.getSharedPreferences("amaan", Context.MODE_PRIVATE).edit().putBoolean(KEY, true).apply()
}
