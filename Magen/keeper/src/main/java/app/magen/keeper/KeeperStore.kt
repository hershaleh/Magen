package app.magen.keeper

import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.util.Base64
import app.magen.lock.core.Credential
import app.magen.lock.core.Deadline
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/** Keeper's small private store: its own code, and the apps (with signing certificate) that handed it ownership. */
object KeeperStore {
    private fun sp(c: Context) = c.getSharedPreferences("keeper", Context.MODE_PRIVATE)

    fun hasPin(c: Context) = sp(c).contains("hash")

    private fun hash(pin: String, salt: ByteArray): String {
        val spec = PBEKeySpec(pin.toCharArray(), salt, 60_000, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun setPin(c: Context, pin: String) {
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        sp(c).edit()
            .putString("salt", Base64.encodeToString(salt, Base64.NO_WRAP))
            .putString("hash", hash(pin, salt))
            .putInt("fails", 0)
            .also { saveLock(it, Deadline.NONE) }
            .apply()
    }

    /**
     * Identifies the current boot, so a monotonic end time is only trusted within the boot that wrote it. -1 when
     * unknown. Same source as Magen's own PIN lockout.
     */
    private fun bootCount(c: Context): Int =
        if (Build.VERSION.SDK_INT >= 24) runCatching { Settings.Global.getInt(c.contentResolver, Settings.Global.BOOT_COUNT) }.getOrDefault(-1) else -1

    private const val LOCK_LEGACY_CAP_MS = 15 * 60_000L

    private fun loadLock(c: Context): Deadline {
        val p = sp(c)
        val wall = p.getLong("lockUntil", 0L)
        if (!p.contains("lockDur")) return Deadline.legacy(wall, LOCK_LEGACY_CAP_MS)
        return Deadline(wall, p.getLong("lockElapsed", -1L), p.getInt("lockBoot", -1), p.getLong("lockDur", LOCK_LEGACY_CAP_MS), p.getLong("lockChk", -1L))
    }

    private fun saveLock(e: android.content.SharedPreferences.Editor, d: Deadline) {
        e.putLong("lockUntil", d.wallUntil).putLong("lockElapsed", d.elapsedUntil).putInt("lockBoot", d.bootId)
            .putLong("lockDur", d.durationMs).putLong("lockChk", d.checkpointElapsed)
    }

    /**
     * Seconds the keypad stays disabled after too many wrong attempts. Measured with the monotonic clock (and the
     * boot id), never with the wall clock alone, so moving the phone's clock forward cannot end the lockout.
     */
    @Synchronized
    fun lockRemaining(c: Context): Int {
        val now = System.currentTimeMillis()
        val elapsed = SystemClock.elapsedRealtime()
        val boot = bootCount(c)
        val d = loadLock(c)
        val ms = d.remainingMs(now, elapsed, boot)
        val seen = d.observe(now, elapsed, boot)
        if (seen !== d) sp(c).edit().also { saveLock(it, seen) }.apply()
        return if (ms > 0) ((ms + 999) / 1000).toInt() else 0
    }

    private fun decode(s: String?): ByteArray? = try { if (s == null) null else Base64.decode(s, Base64.NO_WRAP) } catch (e: IllegalArgumentException) { null }

    /** Missing, empty or damaged stored data is a failed attempt: never a crash, never a success (see [Credential.matches]). */
    @Synchronized
    fun checkPin(c: Context, pin: String): Boolean {
        if (lockRemaining(c) > 0) return false
        val p = sp(c)
        val ok = Credential.matches(pin, decode(p.getString("salt", null)), p.getString("hash", null)) { x, s -> hash(x, s) }
        val e = p.edit()
        if (ok) {
            e.putInt("fails", 0)
        } else {
            val f = p.getInt("fails", 0) + 1
            e.putInt("fails", f)
            if (f >= 5) {
                val delay = minOf(30L * (1L shl minOf(f - 5, 5)), 900L)
                saveLock(e, Deadline.start(delay * 1000, System.currentTimeMillis(), SystemClock.elapsedRealtime(), bootCount(c)))
            }
        }
        e.apply()
        return ok
    }

    // ---- apps that handed ownership to Keeper ------------------------------------------------

    /** SHA-256 of the app's signing certificate(s), or null if it cannot be read. */
    fun certOf(c: Context, pkg: String): String? {
        return try {
            val info = c.packageManager.getPackageInfo(pkg, PackageManager.GET_SIGNING_CERTIFICATES)
            val signers = info.signingInfo?.apkContentsSigners ?: return null
            signers.map { s ->
                MessageDigest.getInstance("SHA-256").digest(s.toByteArray())
                    .joinToString("") { b -> "%02x".format(b) }
            }.sorted().joinToString(",")
        } catch (e: Exception) {
            null
        }
    }

    private fun pins(c: Context): Set<String> = sp(c).getStringSet("pins", emptySet()) ?: emptySet()

    fun addPin(c: Context, pkg: String, cert: String) {
        sp(c).edit().putStringSet("pins", pins(c) + "$pkg|$cert").apply()
    }

    /** True when this exact app (same package AND same signature) once handed its ownership to Keeper. */
    fun isPinned(c: Context, pkg: String, cert: String) = "$pkg|$cert" in pins(c)

    fun pinnedPackages(c: Context): List<String> = pins(c).map { it.substringBefore('|') }.distinct().sorted()
}
