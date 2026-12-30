package app.amaan.family.core

import android.content.Context
import android.content.SharedPreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object Prefs {
    private lateinit var sp: SharedPreferences
    val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    fun init(ctx: Context) {
        sp = ctx.getSharedPreferences("amaan", Context.MODE_PRIVATE)
    }

    const val ROLE_PARENT = "parent"
    const val ROLE_CHILD = "child"

    var role: String?
        get() = sp.getString("role", null)
        set(v) = sp.edit().putString("role", v).apply()

    // ---------------- Child side ----------------

    var deviceName: String
        get() = sp.getString("device_name", "") ?: ""
        set(v) = sp.edit().putString("device_name", v).apply()

    val childId: String
        get() = sp.getString("child_id", null) ?: Crypto.newId().also {
            sp.edit().putString("child_id", it).apply()
        }

    val childSetupDone get() = sp.contains("pin_hash")

    fun setPin(pin: String) {
        val salt = Crypto.b64(Crypto.randomBytes(16))
        sp.edit().putString("pin_salt", salt).putString("pin_hash", Crypto.sha256(salt + pin)).apply()
    }

    private var failedPins = 0
    private var pinLockedUntil = 0L

    /** Returns null on success, or an error: "wrong" / "locked". */
    fun checkPin(pin: String): String? {
        val now = System.currentTimeMillis()
        if (now < pinLockedUntil) return "locked"
        val salt = sp.getString("pin_salt", "") ?: ""
        if (Crypto.sha256(salt + pin) == sp.getString("pin_hash", null)) {
            failedPins = 0
            return null
        }
        if (++failedPins >= 5) {
            failedPins = 0
            pinLockedUntil = now + 60_000
        }
        return "wrong"
    }

    var pairCode: String
        get() = sp.getString("pair_code", null) ?: Crypto.code6().also { pairCode = it }
        set(v) = sp.edit().putString("pair_code", v).apply()

    var parents: List<PairedParent>
        get() = sp.getString("parents", null)?.let { json.decodeFromString(it) } ?: emptyList()
        set(v) = sp.edit().putString("parents", json.encodeToString(v)).apply()

    @get:Synchronized
    val rules: Rules
        get() = sp.getString("rules", null)?.let { json.decodeFromString<Rules>(it) } ?: Rules()

    @Synchronized
    fun updateRules(f: (Rules) -> Rules): Rules {
        val r = f(rules)
        sp.edit().putString("rules", json.encodeToString(r)).apply()
        return r
    }

    var lastWarnKey: String
        get() = sp.getString("last_warn", "") ?: ""
        set(v) = sp.edit().putString("last_warn", v).apply()

    fun clearChild() {
        sp.edit().remove("pin_hash").remove("pin_salt").remove("parents").remove("rules")
            .remove("pair_code").remove("device_name").remove("role").apply()
    }

    // ---------------- Parent side ----------------

    var parentName: String
        get() = sp.getString("parent_name", "") ?: ""
        set(v) = sp.edit().putString("parent_name", v).apply()

    var children: List<ChildDevice>
        get() = sp.getString("children", null)?.let { json.decodeFromString(it) } ?: emptyList()
        set(v) = sp.edit().putString("children", json.encodeToString(v)).apply()

    fun saveChild(c: ChildDevice) {
        val list = children
        children = if (list.any { it.id == c.id }) list.map { if (it.id == c.id) c else it } else list + c
    }

    /** Last known state of each child, so the parent's screens open instantly. */
    fun cachedStatus(id: String): ChildStatus? =
        sp.getString("st_$id", null)?.let { runCatching { json.decodeFromString<ChildStatus>(it) }.getOrNull() }

    fun cacheStatus(id: String, s: ChildStatus) = sp.edit().putString("st_$id", json.encodeToString(s)).apply()

    fun cachedApps(id: String): List<AppInfo>? =
        sp.getString("apps_$id", null)?.let { runCatching { json.decodeFromString<List<AppInfo>>(it) }.getOrNull() }

    fun cacheApps(id: String, a: List<AppInfo>) = sp.edit().putString("apps_$id", json.encodeToString(a)).apply()

    fun today(): String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
}
