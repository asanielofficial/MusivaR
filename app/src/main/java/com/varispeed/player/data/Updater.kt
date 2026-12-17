package com.varispeed.player.data

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.varispeed.player.VarispeedApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app updater. Reads the rolling "latest" release of the GitHub repo (the CI build publishes one APK named
 * MusivaR-0.6.<run>.apk), compares the run number with the installed version, downloads the APK and hands it to
 * the system installer. A private repo needs a read-only token (Settings → Updates).
 */
class Updater(private val app: VarispeedApp) {

    data class Info(val build: Int, val version: String, val assetUrl: String, val size: Long, val notes: String)

    sealed interface State {
        data object Idle : State
        data object Checking : State
        data object UpToDate : State
        data class Available(val info: Info) : State
        data class Downloading(val info: Info, val done: Long, val total: Long) : State
        data class Ready(val info: Info, val file: File) : State
        data class Failed(val message: String) : State
    }

    var state: State by mutableStateOf(State.Idle)
        private set

    /** The update dialog is showing (set by an automatic check that found something, or by the Settings button). */
    var prompt by mutableStateOf(false)

    var lastChecked by mutableStateOf(app.prefs.getLong(KEY_LAST, 0L))
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var job: Job? = null

    val currentBuild: Int by lazy { buildOf(currentVersion) ?: 0 }
    val currentVersion: String by lazy {
        runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: "?"
    }

    private fun buildOf(version: String?): Int? = version?.substringAfterLast('.')?.toIntOrNull()

    private val updDir get() = File(app.cacheDir, "update")

    /** Called when the app opens: a quiet check at most every few hours; only speaks up when there is something new. */
    fun autoCheck() {
        val s = app.settings
        if (!s.updAuto || s.offlineMode) return
        if (System.currentTimeMillis() - lastChecked < AUTO_EVERY_MS) return
        if (state is State.Checking || state is State.Downloading) return
        check(auto = true)
    }

    fun check(auto: Boolean = false) {
        if (state is State.Checking || state is State.Downloading) return
        job?.cancel()
        if (!auto) state = State.Checking
        job = scope.launch {
            val result = withContext(Dispatchers.IO) { runCatching { fetchLatest() } }
            val now = System.currentTimeMillis()
            app.prefs.edit().putLong(KEY_LAST, now).apply()
            lastChecked = now
            result.onSuccess { info ->
                val newer = info != null && info.build > currentBuild
                if (!newer || info == null) {
                    state = State.UpToDate
                    withContext(Dispatchers.IO) { clearCache() }
                } else {
                    // A finished download of this very build is kept, so Install is one tap away.
                    val kept = File(updDir, apkName(info.build))
                    state = if (kept.isFile && kept.length() == info.size && valid(kept, info)) State.Ready(info, kept) else State.Available(info)
                    val skipped = app.settings.updSkip == info.build
                    if (!auto || !skipped) prompt = true
                }
            }.onFailure { e ->
                if (!auto) state = State.Failed(e.message ?: "Could not check for updates")
                else state = State.Idle
            }
        }
    }

    fun download() {
        val info = when (val s = state) {
            is State.Available -> s.info
            is State.Failed -> return check()
            else -> return
        }
        job?.cancel()
        state = State.Downloading(info, 0, info.size)
        job = scope.launch {
            val r = withContext(Dispatchers.IO) { runCatching { fetchApk(info) } }
            r.onSuccess { state = State.Ready(info, it) }
                .onFailure { e ->
                    state = if (e is kotlinx.coroutines.CancellationException) State.Available(info)
                    else State.Failed(e.message ?: "Download failed")
                }
        }
    }

    fun cancelDownload() {
        val s = state
        job?.cancel()
        if (s is State.Downloading) state = State.Available(s.info)
    }

    fun skipThisVersion() {
        val info = when (val s = state) {
            is State.Available -> s.info
            is State.Ready -> s.info
            else -> null
        } ?: return
        app.settings.updSkip = info.build
        prompt = false
    }

    /** Needs the "install unknown apps" permission for MusivaR the first time; sends the person to that switch. */
    fun install() {
        val s = state as? State.Ready ?: return
        if (Build.VERSION.SDK_INT >= 26 && !app.packageManager.canRequestPackageInstalls()) {
            val i = Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { app.startActivity(i) }
            android.widget.Toast.makeText(app, "Allow MusivaR to install apps, then come back and tap Install", android.widget.Toast.LENGTH_LONG).show()
            return
        }
        scope.launch {
            val err = withContext(Dispatchers.IO) { runCatching { commit(s.file) }.exceptionOrNull() }
            if (err != null) state = State.Failed(err.message ?: "Could not start the install")
        }
    }

    /** Result from the system installer, via [UpdateInstallReceiver]. */
    fun onInstallStatus(status: Int, message: String?) {
        when (status) {
            PackageInstaller.STATUS_SUCCESS -> Unit
            PackageInstaller.STATUS_FAILURE_ABORTED -> Unit // cancelled by the person; the file stays for another try
            else -> state = State.Failed(
                (message ?: "The installer refused the update") +
                    if (status == PackageInstaller.STATUS_FAILURE_CONFLICT || status == PackageInstaller.STATUS_FAILURE_INCOMPATIBLE) {
                        " (the installed copy was signed with a different key; uninstall it first)"
                    } else "",
            )
        }
    }

    // ---- network and files (IO thread) ----

    private fun repo() = app.settings.updRepo.trim().ifBlank { DEFAULT_REPO }

    private fun open(url: String, accept: String, auth: Boolean): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 15_000
        c.readTimeout = 30_000
        c.instanceFollowRedirects = false
        c.setRequestProperty("Accept", accept)
        c.setRequestProperty("User-Agent", "MusivaR-updater")
        val token = app.settings.updToken.trim()
        if (auth && token.isNotEmpty()) {
            c.setRequestProperty("Authorization", "Bearer $token")
            c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28")
        }
        return c
    }

    private fun httpError(code: Int, tokenSet: Boolean): String = when (code) {
        401 -> "GitHub rejected the token (expired or wrong)"
        403 -> "GitHub refused the request (rate limit or token lacks access)"
        404 -> if (tokenSet) "Release not found. Check the repository name and that the token can read its contents"
        else "Release not found. If the repository is private, add a read-only token in Settings → Updates"
        else -> "GitHub answered with error $code"
    }

    private fun fetchLatest(): Info? {
        val c = open("https://api.github.com/repos/${repo()}/releases/tags/latest", "application/vnd.github+json", true)
        try {
            val code = c.responseCode
            if (code != 200) error(httpError(code, app.settings.updToken.isNotBlank()))
            val json = JSONObject(c.inputStream.bufferedReader().use { it.readText() })
            val assets = json.optJSONArray("assets") ?: return null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                val name = a.optString("name")
                if (!name.endsWith(".apk")) continue
                val ver = name.removePrefix("MusivaR-").removeSuffix(".apk")
                val build = buildOf(ver) ?: continue
                return Info(build, ver, a.getString("url"), a.optLong("size"), cleanNotes(json.optString("body")))
            }
            return null
        } finally {
            c.disconnect()
        }
    }

    private fun cleanNotes(body: String): String = body.replace("\r", "").trim().take(1500)

    private fun apkName(build: Int) = "MusivaR-0.6.$build.apk"

    private fun clearCache() {
        updDir.listFiles()?.forEach { runCatching { it.delete() } }
    }

    private suspend fun fetchApk(info: Info): File {
        val dir = updDir.apply { mkdirs() }
        dir.listFiles()?.forEach { if (it.name != apkName(info.build) + ".part") runCatching { it.delete() } }
        val part = File(dir, apkName(info.build) + ".part")
        val out = File(dir, apkName(info.build))
        // The API address answers with a redirect to the file host. That host must not get the token, so redirects are followed by hand.
        var url = info.assetUrl
        var auth = true
        var conn: HttpURLConnection? = null
        for (hop in 0..5) {
            val c = open(url, "application/octet-stream", auth)
            val code = c.responseCode
            if (code in 301..303 || code == 307 || code == 308) {
                val next = c.getHeaderField("Location") ?: error("Bad redirect from GitHub")
                c.disconnect()
                url = next
                auth = false
                continue
            }
            if (code != 200) {
                c.disconnect()
                error(httpError(code, app.settings.updToken.isNotBlank()))
            }
            conn = c
            break
        }
        val c = conn ?: error("Too many redirects")
        try {
            val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
            var done = 0L
            var lastUi = 0L
            c.inputStream.use { input ->
                part.outputStream().use { o ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        o.write(buf, 0, n)
                        done += n
                        val now = System.currentTimeMillis()
                        if (now - lastUi > 150) {
                            lastUi = now
                            withContext(Dispatchers.Main) { if (state is State.Downloading) state = State.Downloading(info, done, total) }
                        }
                        kotlin.coroutines.coroutineContext.ensureActive()
                    }
                }
            }
            if (info.size > 0 && part.length() != info.size) error("The download was cut short. Try again")
        } catch (e: Throwable) {
            runCatching { part.delete() }
            throw e
        } finally {
            c.disconnect()
        }
        out.delete()
        if (!part.renameTo(out)) error("Could not save the update")
        if (!valid(out, info)) {
            out.delete()
            error("The downloaded file is not a valid MusivaR update")
        }
        return out
    }

    /** Right app, and really newer than what is installed. The system installer still checks the signing key. */
    private fun valid(f: File, info: Info): Boolean {
        val pi = app.packageManager.getPackageArchiveInfo(f.path, 0) ?: return false
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
        val mine = if (Build.VERSION.SDK_INT >= 28) {
            app.packageManager.getPackageInfo(app.packageName, 0).longVersionCode
        } else @Suppress("DEPRECATION") app.packageManager.getPackageInfo(app.packageName, 0).versionCode.toLong()
        return pi.packageName == app.packageName && code > mine && buildOf(pi.versionName) == info.build
    }

    private fun commit(file: File) {
        val installer = app.packageManager.packageInstaller
        val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(app.packageName)
            if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        installer.openSession(id).use { s ->
            file.inputStream().use { i -> s.openWrite("musivar.apk", 0, file.length()).use { o -> i.copyTo(o); s.fsync(o) } }
            val intent = Intent(app, UpdateInstallReceiver::class.java).setAction(ACTION_INSTALL_RESULT).setPackage(app.packageName)
            val flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT or
                (if (Build.VERSION.SDK_INT >= 31) android.app.PendingIntent.FLAG_MUTABLE else 0)
            val pi = android.app.PendingIntent.getBroadcast(app, id, intent, flags)
            s.commit(pi.intentSender)
        }
    }

    companion object {
        const val DEFAULT_REPO = "asanielofficial/MusivaR"
        const val ACTION_INSTALL_RESULT = "com.musivar.player.UPDATE_INSTALL_RESULT"
        private const val KEY_LAST = "upd_last_check"
        private const val AUTO_EVERY_MS = 6 * 60 * 60 * 1000L
    }
}

/** Receives the system installer's answer. The first answer is usually "needs the person to confirm", which opens that screen. */
class UpdateInstallReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)
        val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE)
        if (status == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            @Suppress("DEPRECATION")
            val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
            else intent.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)
            confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(confirm) }
            return
        }
        (context.applicationContext as? VarispeedApp)?.updater?.onInstallStatus(status, message)
    }
}
