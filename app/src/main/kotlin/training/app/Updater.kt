package training.app

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import android.provider.Settings
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates from the GitHub releases of the public repo: releases tagged `app-vX.Y.Z` carry `training.apk`
 * (published by scripts/release-app.sh). Android only installs one signed with the same key.
 */
object Updater {
    private const val RELEASES = "https://api.github.com/repos/zigakorosak/training-tracker/releases?per_page=20"
    private const val ASSET = "training.apk"

    sealed interface State {
        data class Available(val version: String, val url: String) : State
        data class Downloading(val version: String, val percent: Int) : State
        data class Installing(val version: String) : State
        data class Failed(val version: String, val url: String, val message: String) : State
    }

    private val _state = MutableStateFlow<State?>(null)
    val state: StateFlow<State?> = _state
    private var checked = false

    fun installedVersion(context: Context): String =
        context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"

    /**
     * Finds a release newer than the installed version: once per process, or again with [force] (pull to refresh).
     * Offline or rate-limited: stays quiet. Returns the newer version, or null.
     */
    suspend fun check(context: Context, force: Boolean = false): String? {
        if (checked && !force) return (_state.value as? State.Available)?.version
        checked = true
        // a download or install in progress is left alone
        if (_state.value is State.Downloading || _state.value is State.Installing) return null
        val installed = installedVersion(context)
        val found = withContext(Dispatchers.IO) {
            runCatching {
                val conn = URL(RELEASES).openConnection() as HttpURLConnection
                conn.setRequestProperty("Accept", "application/vnd.github+json")
                conn.connectTimeout = 10_000
                conn.readTimeout = 10_000
                val releases = conn.inputStream.bufferedReader().use { JSONArray(it.readText()) }
                (0 until releases.length()).map { releases.getJSONObject(it) }
                    .filter { !it.optBoolean("draft") && !it.optBoolean("prerelease") }
                    .mapNotNull { r ->
                        val version = r.optString("tag_name").removePrefix("app-v").takeIf { r.optString("tag_name").startsWith("app-v") }
                            ?: return@mapNotNull null
                        val assets = r.getJSONArray("assets")
                        val url = (0 until assets.length()).map { assets.getJSONObject(it) }
                            .firstOrNull { it.optString("name") == ASSET }?.optString("browser_download_url")
                            ?: return@mapNotNull null
                        version to url
                    }
                    .maxWithOrNull { a, b -> compareVersions(a.first, b.first) }
            }.getOrNull()
        }
        if (found != null && compareVersions(found.first, installed) > 0) {
            if (_state.value !is State.Failed || (_state.value as State.Failed).version != found.first) {
                _state.value = State.Available(found.first, found.second)
            }
            return found.first
        }
        return null
    }

    /** Downloads the APK and hands it to the system installer, which asks the user to confirm. */
    suspend fun install(context: Context, version: String, url: String) {
        val app = context.applicationContext
        if (!app.packageManager.canRequestPackageInstalls()) {
            // one-time switch: "Allow from this source"; the banner stays so the user taps Update again
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${app.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            return
        }
        _state.value = State.Downloading(version, 0)
        val result = withContext(Dispatchers.IO) {
            runCatching {
                val installer = app.packageManager.packageInstaller
                val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL)
                if (Build.VERSION.SDK_INT >= 31) params.setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
                val sessionId = installer.createSession(params)
                installer.openSession(sessionId).use { session ->
                    val conn = URL(url).openConnection() as HttpURLConnection // follows GitHub's redirect to the file host
                    conn.connectTimeout = 15_000
                    conn.readTimeout = 30_000
                    val total = conn.contentLengthLong
                    conn.inputStream.use { input ->
                        session.openWrite(ASSET, 0, total).use { out ->
                            val buf = ByteArray(64 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                if (total > 0) _state.value = State.Downloading(version, (done * 100 / total).toInt())
                            }
                            session.fsync(out)
                        }
                    }
                    val intent = Intent(app, InstallResultReceiver::class.java).putExtra("version", version).putExtra("url", url)
                    val pending = PendingIntent.getBroadcast(app, sessionId, intent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                    session.commit(pending.intentSender)
                }
            }
        }
        result.exceptionOrNull()?.let { failed(version, url, it.message ?: it.toString()) }
            ?: run { _state.value = State.Installing(version) }
    }

    internal fun failed(version: String, url: String, message: String) {
        _state.value = State.Failed(version, url, message)
    }

    fun dismiss() {
        _state.value = null
    }

    /** Numeric compare of dotted versions: 0.10.0 > 0.9.2. */
    fun compareVersions(a: String, b: String): Int {
        val x = a.split('.', '-').map { it.toIntOrNull() ?: 0 }
        val y = b.split('.', '-').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(x.size, y.size)) {
            val c = (x.getOrElse(i) { 0 }).compareTo(y.getOrElse(i) { 0 })
            if (c != 0) return c
        }
        return 0
    }
}

/** Status of an install session: shows the system confirmation, or reports why it failed. */
class InstallResultReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val version = intent.getStringExtra("version") ?: ""
        val url = intent.getStringExtra("url") ?: ""
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                else intent.getParcelableExtra(Intent.EXTRA_INTENT)
                confirm?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)?.let(context::startActivity)
            }
            PackageInstaller.STATUS_SUCCESS -> Updater.dismiss() // normally the process is replaced before this
            else -> {
                val message = intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE) ?: "status $status"
                Updater.failed(version, url, if (status == PackageInstaller.STATUS_FAILURE_ABORTED) {
                    // Samsung's Auto Blocker cancels installs from outside the stores without saying so
                    "cancelled (on Samsung, turn off Auto Blocker in Settings → Security and privacy, then Retry)"
                } else message)
            }
        }
    }
}
