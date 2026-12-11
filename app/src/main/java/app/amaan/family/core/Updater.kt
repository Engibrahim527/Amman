package app.amaan.family.core

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.os.Build
import app.amaan.family.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates come from the project's GitHub Pages site (update/latest.json) or its "Releases" page.
 * - Phones where Amaan is Device Owner (maximum protection) update silently.
 * - Other phones show "Update available" and Android asks once to confirm.
 * Android only accepts an update signed with the same key as the installed app,
 * so nobody else can push a fake update.
 */
object Updater {
    @Serializable
    private data class Release(val tag_name: String, val body: String? = null, val assets: List<Asset> = emptyList())

    @Serializable
    private data class Asset(val name: String, val browser_download_url: String)

    data class Update(val version: String, val url: String, val notes: String)

    /** update/latest.json on the repository's GitHub Pages site. */
    @Serializable
    private data class PagesManifest(val version: String, val url: String, val notes: String = "")

    private fun pagesManifestUrl(): String {
        val (owner, repo) = BuildConfig.UPDATE_REPO.split('/', limit = 2)
        return "https://${owner.lowercase()}.github.io/$repo/update/latest.json"
    }

    val enabled get() = BuildConfig.UPDATE_REPO.contains('/')

    /** "1.0.10" > "1.0.9" */
    fun isNewer(remote: String, local: String): Boolean {
        val r = remote.trimStart('v', 'V').split('.', '-').map { it.toIntOrNull() ?: 0 }
        val l = local.trimStart('v', 'V').split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(r.size, l.size)) {
            val a = r.getOrElse(i) { 0 }
            val b = l.getOrElse(i) { 0 }
            if (a != b) return a > b
        }
        return false
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 30_000
            setRequestProperty("User-Agent", "Amaan-Updater")
            setRequestProperty("Accept", "application/vnd.github+json")
        }

    /**
     * Returns the newest version if it is newer than this one, otherwise null.
     * Two sources: the GitHub Pages site (update/latest.json) and GitHub Releases.
     */
    suspend fun check(): Update? = withContext(Dispatchers.IO) {
        if (!enabled) return@withContext null
        listOfNotNull(fromPages(), fromReleases())
            .filter { isNewer(it.version, BuildConfig.VERSION_NAME) }
            .reduceOrNull { a, b -> if (isNewer(b.version, a.version)) b else a }
    }

    private fun get(url: String): String? = runCatching {
        val c = open(url)
        try {
            if (c.responseCode != 200) null else c.inputStream.bufferedReader().use { it.readText() }
        } finally {
            c.disconnect()
        }
    }.getOrNull()

    private fun fromPages(): Update? = runCatching {
        val m = Prefs.json.decodeFromString<PagesManifest>(get(pagesManifestUrl()) ?: return null)
        if (!m.url.startsWith("https://")) return null
        Update(m.version.trimStart('v'), m.url, m.notes)
    }.getOrNull()

    private fun fromReleases(): Update? = runCatching {
        val body = get("https://api.github.com/repos/${BuildConfig.UPDATE_REPO}/releases/latest") ?: return null
        val rel = Prefs.json.decodeFromString<Release>(body)
        val apk = rel.assets.firstOrNull { it.name.endsWith(".apk") } ?: return null
        Update(rel.tag_name.trimStart('v'), apk.browser_download_url, rel.body.orEmpty())
    }.getOrNull()

    suspend fun download(ctx: Context, u: Update, onProgress: (Float) -> Unit = {}): File =
        withContext(Dispatchers.IO) {
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.forEach { it.delete() }
            val out = File(dir, "amaan-${u.version}.apk")
            // GitHub redirects release downloads to its CDN (https -> https, followed automatically).
            val c = open(u.url).apply { instanceFollowRedirects = true }
            try {
                if (c.responseCode != 200) throw java.io.IOException("HTTP ${c.responseCode}")
                val total = c.contentLengthLong.takeIf { it > 0 } ?: -1L
                c.inputStream.use { input ->
                    out.outputStream().use { o ->
                        val buf = ByteArray(64 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            o.write(buf, 0, n)
                            done += n
                            if (total > 0) onProgress(done.toFloat() / total)
                        }
                    }
                }
            } finally {
                c.disconnect()
            }
            out
        }

    /** Phones that aren't Device Owner need "Install unknown apps" allowed for Amaan, once. */
    fun canInstall(ctx: Context) = isDeviceOwner(ctx) || ctx.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(ctx: Context) = Intent(
        android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
        android.net.Uri.parse("package:${ctx.packageName}")
    )

    private fun isDeviceOwner(ctx: Context) =
        ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java).isDeviceOwnerApp(ctx.packageName)

    fun install(ctx: Context, apk: File) {
        val installer = ctx.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(ctx.packageName)
            if (Build.VERSION.SDK_INT >= 31)
                setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            s.openWrite("amaan.apk", 0, apk.length()).use { out ->
                apk.inputStream().use { it.copyTo(out) }
                s.fsync(out)
            }
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
            val pi = PendingIntent.getBroadcast(ctx, id, Intent(ctx, InstallReceiver::class.java), flags)
            s.commit(pi.intentSender)
        }
    }

    // ---- automatic checks (used by the child's background service)

    private const val CHECK_EVERY_MS = 6 * 60 * 60_000L

    fun dueForCheck(ctx: Context): Boolean {
        val sp = ctx.getSharedPreferences("amaan_update", Context.MODE_PRIVATE)
        val now = System.currentTimeMillis()
        if (now - sp.getLong("last", 0) < CHECK_EVERY_MS) return false
        sp.edit().putLong("last", now).apply()
        return true
    }

    /** Child phones with maximum protection: download and install silently. */
    suspend fun autoUpdateIfOwner(ctx: Context) {
        if (!enabled || !isDeviceOwner(ctx)) return
        val u = check() ?: return
        runCatching { install(ctx, download(ctx, u)) }
    }
}

/** Receives the result of an install; asks the user to confirm when Android requires it. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, -1) == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT) ?: return
            confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(confirm) }
        }
    }
}
