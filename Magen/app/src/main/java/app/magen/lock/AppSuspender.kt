package app.magen.lock

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Telephony
import android.view.inputmethod.InputMethodManager
import app.magen.lock.core.AppBlockStatus
import app.magen.lock.core.AppEnforcer
import app.magen.lock.core.Mechanism
import app.magen.lock.core.SelfGuard
import app.magen.lock.core.SuspendApi
import app.magen.lock.core.SuspendCapability
import app.magen.lock.core.Verdict

/**
 * Android side of whole-app blocking through Device Owner suspension (API 24+). The decisions come from the central
 * policy ([RuleRuntime] / BlockEngine); the safety gate decides whether suspension may be used at all; the logic that
 * calls Android and verifies it is [AppEnforcer], tested on the JVM with a fake. This file only wires real Android.
 *
 * Suspension needs Device Owner. Without it (or when the gate refuses) nothing is suspended and the accessibility
 * service stays the only mechanism, reported as unverified.
 */
object AppSuspender {
    private const val PREFS = "magen_suspend"
    private const val KEY = "managed"
    private const val EVERY_MS = 5_000L

    @Volatile
    var statuses: List<AppBlockStatus> = emptyList()
        private set

    @Volatile
    var lastError: String? = null
        private set

    /** Why suspension is not in use right now, or null while it is available. */
    @Volatile
    var unavailableReason: String? = null
        private set

    /** Apps Android reports as suspended that Magen does not manage (from the last sync). */
    @Volatile
    var unmanagedSuspended: List<String> = emptyList()
        private set

    /** Uptime of the last completed sync, or 0 when none ran in this process. */
    @Volatile
    var lastSyncAt = 0L
        private set

    /** How old the last sync is, or null when none ran in this process. */
    fun ageMs(): Long? = if (lastSyncAt == 0L) null else SystemClock.elapsedRealtime() - lastSyncAt

    @Volatile
    private var lastRun = 0L
    private var enforcer: AppEnforcer? = null
    private var enforcerCtx: Context? = null

    private fun prefs(ctx: Context) = ctx.applicationContext.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun loadManaged(ctx: Context): Set<String> =
        prefs(ctx).getStringSet(KEY, emptySet())?.toSet() ?: emptySet()

    private fun saveManaged(ctx: Context, s: Set<String>): Boolean =
        prefs(ctx).edit().putStringSet(KEY, s.toSet()).commit()

    private class RealApi(val ctx: Context) : SuspendApi {
        val d: DevicePolicyManager = ctx.getSystemService(DevicePolicyManager::class.java)
        val a: ComponentName = Policy.admin(ctx)

        override fun setSuspended(pkgs: List<String>, suspended: Boolean): List<String> {
            if (Build.VERSION.SDK_INT < 24) throw UnsupportedOperationException("API < 24")
            // While Device Owner is being released nothing may be suspended again, even by a sync that began earlier.
            if (suspended && Policy.ownerRemovalPending) throw IllegalStateException("release in progress")
            // Never reaches Android with Magen, its Keeper or an empty list.
            val safe = SelfGuard.withoutProtected(pkgs)
            if (safe.isEmpty()) return emptyList()
            return d.setPackagesSuspended(a, safe.toTypedArray(), suspended).toList()
        }

        override fun isInstalled(pkg: String): Boolean = installed(ctx, pkg, lookupFailureMeansInstalled = true)

        override fun isSuspended(pkg: String): Boolean? =
            if (Build.VERSION.SDK_INT < 24) null else runCatching { d.isPackageSuspended(a, pkg) }.getOrNull()
    }

    @Synchronized
    private fun enforcer(ctx: Context): AppEnforcer {
        val app = ctx.applicationContext
        val e = enforcer
        if (e != null && enforcerCtx === app) return e
        return AppEnforcer(RealApi(app), loadManaged(app)) { saveManaged(app, it) }.also { enforcer = it; enforcerCtx = app }
    }

    /** Suspension may be used only as Device Owner, on API 24+, with a verified release path and recovery path. */
    fun capability(ctx: Context): SuspendCapability {
        if (Build.VERSION.SDK_INT < 24) return SuspendCapability.unavailable("השעיה דורשת אנדרואיד 7 ומעלה")
        if (Policy.ownerRemovalPending) return SuspendCapability.unavailable("שחרור Device Owner מתבצע כעת")
        if (!Policy.isOwner(ctx)) return SuspendCapability.unavailable("מגן אינה Device Owner")
        val v = Policy.strongProtectionVerdict(ctx)
        return if (v is Verdict.Refused) SuspendCapability.unavailable(v.reason) else SuspendCapability.ok()
    }

    /** Packages that must never be suspended: Magen, Keeper, the system parts the person needs to reach help and recovery. */
    fun essentialPackages(ctx: Context): Set<String> {
        val out = HashSet<String>(SelfGuard.protectedPackages())
        out += Catalog.SETTINGS
        out += Catalog.INSTALLERS
        out += Catalog.TRANSIENT
        out += listOf("android", "com.android.systemui", "com.android.emergency", "com.android.phone", "com.android.server.telecom")
        runCatching {
            ctx.packageManager.resolveActivity(
                android.content.Intent(android.content.Intent.ACTION_MAIN).addCategory(android.content.Intent.CATEGORY_HOME),
                PackageManager.MATCH_DEFAULT_ONLY,
            )?.activityInfo?.packageName?.let { out += it }
        }
        runCatching { ctx.getSystemService(android.telecom.TelecomManager::class.java)?.defaultDialerPackage?.let { out += it } }
        runCatching { Telephony.Sms.getDefaultSmsPackage(ctx)?.let { out += it } }
        runCatching { ctx.getSystemService(InputMethodManager::class.java).enabledInputMethodList.forEach { out += it.packageName } }
        return out
    }

    /** False only when Android says the package does not exist; any other failure counts as installed when asked to. */
    private fun installed(ctx: Context, pkg: String, lookupFailureMeansInstalled: Boolean = false): Boolean =
        try {
            ctx.packageManager.getApplicationInfo(pkg, 0); true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        } catch (t: Throwable) {
            lookupFailureMeansInstalled
        }

    /**
     * Decides every app that has a rule of its own (schedule, quota, group) with the central engine, then enforces the
     * result and records what was really achieved. Throttled; safe to call often. Never throws.
     */
    fun sync(ctx: Context, accessibilityRunning: Boolean, force: Boolean = false) {
        val now = SystemClock.uptimeMillis()
        if (!force && now - lastRun < EVERY_MS) return
        lastRun = now
        try {
            val app = ctx.applicationContext
            val essential = essentialPackages(app)
            val candidates = RuleStore.config.apps.keys.filter { installed(app, it) }
            // Approved extra time lifts only the source it was approved for; any other active source keeps the app suspended.
            val desired = RuleRuntime.blockedNow(app, candidates) { it in essential }.mapNotNull { (pkg, sources) ->
                val left = runCatching { ExtrasStore.remainingSources(pkg, sources) }.getOrDefault(sources)
                if (left.isEmpty()) null else pkg to left
            }.toMap()
            val cap = capability(app)
            unavailableReason = cap.reason
            val r = enforcer(app).sync(desired, { it in essential }, cap, accessibilityRunning, candidates)
            statuses = r.statuses
            runCatching { notifyNewlySuspended(app, r.statuses) }
            unmanagedSuspended = r.unmanagedSuspended.sorted()
            lastSyncAt = SystemClock.elapsedRealtime()
            lastError = r.error ?: if (r.resumeFailed.isNotEmpty()) "לא ניתן היה לשחרר: ${r.resumeFailed.joinToString()}" else null
        } catch (t: Throwable) {
            lastError = "סנכרון האכיפה נכשל: ${t.javaClass.simpleName}"
        }
    }

    /**
     * A suspended app cannot open, so the child could not reach any request screen. When an app becomes suspended and a
     * request is possible, one quiet notification opens Magen's request screen for that app and rule. It releases nothing.
     */
    private fun notifyNewlySuspended(ctx: Context, statuses: List<AppBlockStatus>) {
        val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val now = statuses.filter { it.mechanism == Mechanism.DEVICE_OWNER_SUSPEND && it.blockedByPolicy }.map { it.pkg }.toSet()
        val before = sp.getStringSet("notified", emptySet()) ?: emptySet()
        sp.edit().putStringSet("notified", now).apply()
        if (!ExtrasStore.partnerPaired) return
        val nm = ctx.getSystemService(android.app.NotificationManager::class.java) ?: return
        for (pkg in now - before) {
            val src = ExtraEligibility.of(ctx, pkg).source ?: continue
            if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
                nm.createNotificationChannel(android.app.NotificationChannel("magen_requests", "בקשות אישור", android.app.NotificationManager.IMPORTANCE_LOW))
            }
            if (!androidx.core.app.NotificationManagerCompat.from(ctx).areNotificationsEnabled()) return
            val label = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
            val open = android.app.PendingIntent.getActivity(
                ctx, pkg.hashCode(), ExtraEligibility.requestIntent(ctx, pkg, src),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = androidx.core.app.NotificationCompat.Builder(ctx, "magen_requests")
                .setSmallIcon(R.drawable.ic_fg)
                .setContentTitle("$label הושהתה")
                .setContentText("${app.magen.lock.core.ExtraPolicy.label(src)} · הקש כדי לבקש אישור")
                .setContentIntent(open).setAutoCancel(true).build()
            try { androidx.core.app.NotificationManagerCompat.from(ctx).notify("req:$pkg".hashCode(), n) } catch (_: SecurityException) { }
        }
    }

    /**
     * Resumes everything Magen suspended. Used by the staged release, so Device Owner is never given up while an app
     * is still suspended. Returns the apps Android still reports as suspended, or null when that could not be read.
     */
    fun resumeAll(ctx: Context): List<String>? {
        val app = ctx.applicationContext
        return try {
            val e = enforcer(app)
            val cap = SuspendCapability.unavailable("שחרור")
            e.sync(emptyMap(), { false }, cap, false)
            remaining(app)
        } catch (t: Throwable) {
            null
        }
    }

    /** Managed apps Android still reports as suspended; null when a reading failed. */
    fun remaining(ctx: Context): List<String>? {
        val app = ctx.applicationContext
        val managed = loadManaged(app)
        if (managed.isEmpty()) return emptyList()
        if (Build.VERSION.SDK_INT < 24) return null
        val api = RealApi(app)
        val out = ArrayList<String>()
        for (p in managed) {
            if (!installed(app, p, lookupFailureMeansInstalled = true)) continue // gone with its suspension
            when (api.isSuspended(p)) {
                true -> out += p
                null -> return null
                false -> Unit
            }
        }
        // Magen's own record lists it as managed but Android says it is not suspended: nothing remains for it.
        return out.sorted()
    }

    // ---- keeping the sync alive without the accessibility service --------------------------------------------

    private const val ALARM_CODE = 7301
    private const val ALARM_EVERY_MS = 60_000L

    /** True while there is something to keep in step: an app with a rule, or an app Magen holds suspended. */
    fun needsWatching(ctx: Context): Boolean =
        RuleStore.config.apps.isNotEmpty() || loadManaged(ctx.applicationContext).isNotEmpty()

    private fun alarmIntent(ctx: Context): android.app.PendingIntent =
        android.app.PendingIntent.getBroadcast(
            ctx.applicationContext, ALARM_CODE,
            android.content.Intent(ctx.applicationContext, SyncReceiver::class.java),
            android.app.PendingIntent.FLAG_UPDATE_CURRENT or android.app.PendingIntent.FLAG_IMMUTABLE,
        )

    /**
     * Arms one inexact alarm (no extra permission, no background service). Each alarm runs [sync] and arms the next
     * one only while [needsWatching]. Android may delay it in Doze, and a force-stop or reboot clears it, which is why
     * boot, app update, a rule change and every service tick also call this. It is a safety net, not a promise of
     * exact timing.
     */
    fun schedule(ctx: Context) {
        val app = ctx.applicationContext
        runCatching {
            val am = app.getSystemService(android.app.AlarmManager::class.java)
            val pi = alarmIntent(app)
            if (!needsWatching(app)) { am.cancel(pi); return }
            val at = SystemClock.elapsedRealtime() + ALARM_EVERY_MS
            if (Build.VERSION.SDK_INT >= 23) am.setAndAllowWhileIdle(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
            else am.set(android.app.AlarmManager.ELAPSED_REALTIME_WAKEUP, at, pi)
        }
    }

    /** Runs a forced sync on a worker thread (for a rule change, boot or the alarm) and re-arms the alarm. */
    fun requestSync(ctx: Context, done: (() -> Unit)? = null) {
        val app = ctx.applicationContext
        Thread {
            try {
                sync(app, accessibilityRunning = Policy.accessibilityOn(app), force = true)
            } catch (t: Throwable) {
                lastError = "סנכרון האכיפה נכשל: ${t.javaClass.simpleName}"
            } finally {
                schedule(app)
                done?.invoke()
            }
        }.start()
    }
}
