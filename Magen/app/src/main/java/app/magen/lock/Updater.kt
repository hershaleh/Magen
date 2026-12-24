package app.magen.lock

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.FileProvider
import app.magen.lock.core.UpdateCheck
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * In-app update: looks up the newest GitHub release, downloads its APK, checks that it is Magen signed with the
 * same key, and hands it to the system installer. Nothing is sent to the server except the plain HTTP request.
 */
object Updater {
    const val LATEST_URL = "https://api.github.com/repos/hershaleh/Magen/releases/latest"
    private const val WINDOW_MS = 5 * 60 * 1000L

    sealed interface State {
        object Idle : State
        object Checking : State
        object UpToDate : State
        data class Available(val code: Int, val url: String) : State
        data class Downloading(val percent: Int) : State
        object Verifying : State
        data class Ready(val code: Int) : State
        data class Failed(@StringRes val message: Int, val detail: String? = null) : State
    }

    var state by mutableStateOf<State>(State.Idle)
        private set

    @Volatile private var installWindowUntil = 0L

    /** True for a few minutes after the person taps "install", so Magen's own protection lets that dialog through. */
    fun windowOpen(): Boolean = SystemClock.elapsedRealtime() < installWindowUntil

    @Suppress("DEPRECATION")
    fun currentCode(ctx: Context): Int {
        val info = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
    }

    fun check(ctx: Context) {
        if (state is State.Checking || state is State.Downloading) return
        state = State.Checking
        val app = ctx.applicationContext
        Thread {
            state = try {
                val conn = open(LATEST_URL)
                try {
                    if (conn.responseCode == 404) State.Failed(R.string.update_no_release)
                    else if (conn.responseCode != 200) State.Failed(R.string.update_failed)
                    else {
                        val json = JSONObject(conn.inputStream.bufferedReader().use { it.readText() })
                        val code = UpdateCheck.codeFromTag(json.optString("tag_name"))
                        var apk: String? = null
                        val assets = json.optJSONArray("assets")
                        if (assets != null) for (i in 0 until assets.length()) {
                            val u = assets.getJSONObject(i).optString("browser_download_url")
                            if (UpdateCheck.isTrustedApkUrl(u)) { apk = u; break }
                        }
                        if (code == null || apk == null) State.Failed(R.string.update_no_release)
                        else if (UpdateCheck.isNewer(code, currentCode(app))) State.Available(code, apk)
                        else State.UpToDate
                    }
                } finally { conn.disconnect() }
            } catch (t: Throwable) {
                State.Failed(R.string.update_failed, t.javaClass.simpleName)
            }
        }.start()
    }

    fun download(ctx: Context) {
        val s = state as? State.Available ?: return
        val app = ctx.applicationContext
        state = State.Downloading(0)
        Thread {
            state = try {
                val dir = File(app.cacheDir, "updates").apply { mkdirs() }
                val out = File(dir, "Magen-update.apk")
                val conn = open(s.url)
                try {
                    if (conn.responseCode != 200) throw IllegalStateException("http ${conn.responseCode}")
                    val total = conn.contentLength.toLong()
                    conn.inputStream.use { input ->
                        out.outputStream().use { o ->
                            val buf = ByteArray(32 * 1024)
                            var done = 0L
                            while (true) {
                                val n = input.read(buf)
                                if (n < 0) break
                                o.write(buf, 0, n)
                                done += n
                                if (total > 0) state = State.Downloading((done * 100 / total).toInt())
                            }
                        }
                    }
                } finally { conn.disconnect() }
                state = State.Verifying
                if (verify(app, out)) State.Ready(s.code) else { out.delete(); State.Failed(R.string.update_bad_apk) }
            } catch (t: Throwable) {
                // A download that stopped half-way must not stay on disk, and must never be offered for install.
                runCatching { File(File(app.cacheDir, "updates"), "Magen-update.apk").delete() }
                State.Failed(R.string.update_failed, t.javaClass.simpleName + (t.message?.let { ": " + it.take(60) } ?: ""))
            }
        }.start()
    }

    /**
     * The downloaded file must be Magen itself, newer than this build, and signed by the same certificate(s) as the
     * installed app. If either set of certificates cannot be read the file is refused (fail closed).
     */
    @Suppress("DEPRECATION")
    private fun verify(ctx: Context, apk: File): Boolean {
        val pm = ctx.packageManager
        val flag = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val theirs = pm.getPackageArchiveInfo(apk.path, flag) ?: return false
        if (theirs.packageName != ctx.packageName) return false
        val code = if (Build.VERSION.SDK_INT >= 28) theirs.longVersionCode.toInt() else theirs.versionCode
        if (code <= currentCode(ctx)) return false
        val ours = pm.getPackageInfo(ctx.packageName, flag)
        return UpdateCheck.sameSigner(certs(ours), certs(theirs))
    }

    @Suppress("DEPRECATION")
    private fun certs(info: android.content.pm.PackageInfo): Set<String> {
        val sigs = if (Build.VERSION.SDK_INT >= 28) {
            val si = info.signingInfo
            if (si == null) null else if (si.hasMultipleSigners()) si.apkContentsSigners else si.signingCertificateHistory
        } else info.signatures
        return sigs?.map { it.toCharsString() }?.toSet().orEmpty()
    }

    /** Opens the system installer. If installing from Magen is not yet allowed, opens that permission page first. */
    fun install(ctx: Context) {
        if (state !is State.Ready) return
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            )
            installWindowUntil = SystemClock.elapsedRealtime() + WINDOW_MS
            return
        }
        val file = File(File(ctx.cacheDir, "updates"), "Magen-update.apk")
        if (!file.exists()) { state = State.Failed(R.string.update_failed); return }
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.updates", file)
        installWindowUntil = SystemClock.elapsedRealtime() + WINDOW_MS
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    private fun open(url: String): HttpURLConnection =
        (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 10_000
            readTimeout = 20_000
            setRequestProperty("Accept", "application/vnd.github+json")
            setRequestProperty("User-Agent", "Magen-Updater")
        }
}
