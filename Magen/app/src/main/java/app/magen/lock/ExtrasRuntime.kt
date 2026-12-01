package app.magen.lock

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import android.telephony.SmsManager
import androidx.core.content.ContextCompat
import app.magen.lock.core.Accountability
import app.magen.lock.core.Geo
import app.magen.lock.core.PlaceRule

/** Android side of places and the partner: reads the location, sends the partner's alerts and builds reports. */
object ExtrasRuntime {
    private val inside = HashSet<String>()
    private var lastEval = 0L
    private var listening = false
    private val listener = LocationListener { }
    private val lastAlert = HashMap<String, Long>()

    fun hasLocationPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED ||
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED

    fun hasSmsPermission(ctx: Context) =
        ContextCompat.checkSelfPermission(ctx, Manifest.permission.SEND_SMS) == PackageManager.PERMISSION_GRANTED

    @android.annotation.SuppressLint("MissingPermission")
    private fun lastKnown(ctx: Context): Location? {
        if (!hasLocationPermission(ctx)) return null
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return null
        var best: Location? = null
        for (p in listOf(LocationManager.GPS_PROVIDER, LocationManager.NETWORK_PROVIDER, LocationManager.PASSIVE_PROVIDER)) {
            val l = try { lm.getLastKnownLocation(p) } catch (_: SecurityException) { null } catch (_: IllegalArgumentException) { null }
            if (l != null && (best == null || l.time > best.time)) best = l
        }
        return best?.takeIf { System.currentTimeMillis() - it.time < 45 * 60_000L }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun ensureUpdates(ctx: Context) {
        if (listening || !hasLocationPermission(ctx)) return
        val lm = ctx.getSystemService(LocationManager::class.java) ?: return
        try {
            lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 120_000L, 50f, listener, Looper.getMainLooper())
            listening = true
        } catch (_: Exception) {
        }
    }

    /** The place rules that apply right now (the person is inside the place). Re-evaluated at most once a minute. */
    fun activeRules(ctx: Context): List<PlaceRule> {
        if (ExtrasStore.placeRules.isEmpty()) return emptyList()
        ensureUpdates(ctx)
        val now = SystemClock.elapsedRealtime()
        if (now - lastEval > 60_000L) {
            lastEval = now
            val loc = lastKnown(ctx)
            if (loc == null) {
                inside.clear()
            } else {
                for (p in ExtrasStore.places) {
                    val was = p.name in inside
                    if (Geo.inside(p, loc.latitude, loc.longitude, was)) inside.add(p.name) else inside.remove(p.name)
                }
            }
        }
        return ExtrasStore.placeRules.filter { it.placeName in inside }
    }

    fun currentPlaceNames(): Set<String> = inside.toSet()

    // ---- time guard ----------------------------------------------------------------------------

    /** Forces automatic date and time on or off. Only a Device Owner may; returns whether it was applied. */
    fun applyTimeGuard(ctx: Context, on: Boolean): Boolean = try {
        val dpm = ctx.getSystemService(android.app.admin.DevicePolicyManager::class.java)
        if (!dpm.isDeviceOwnerApp(ctx.packageName)) false
        else {
            val admin = Policy.admin(ctx)
            if (android.os.Build.VERSION.SDK_INT >= 30) dpm.setAutoTimeEnabled(admin, on)
            else @Suppress("DEPRECATION") dpm.setAutoTimeRequired(admin, on)
            true
        }
    } catch (_: Exception) {
        false
    }

    // ---- event notifications -------------------------------------------------------------------

    private const val EVENT_CHANNEL = "magen_events"

    private fun levelOf(severityName: String) = when (severityName) { "CRITICAL" -> 1; "HIGH" -> 2; "MEDIUM" -> 3; else -> 4 }

    /** Creates the event channel (a no-op when it exists), so its sound and vibration can be edited in Android. */
    fun ensureEventChannel(ctx: Context) {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            ctx.getSystemService(android.app.NotificationManager::class.java).createNotificationChannel(
                android.app.NotificationChannel(EVENT_CHANNEL, "אירועי הגנה", android.app.NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    fun openChannelSettings(ctx: Context) {
        ensureEventChannel(ctx)
        val i = if (android.os.Build.VERSION.SDK_INT >= 26)
            Intent(android.provider.Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                .putExtra(android.provider.Settings.EXTRA_APP_PACKAGE, ctx.packageName)
                .putExtra(android.provider.Settings.EXTRA_CHANNEL_ID, EVENT_CHANNEL)
        else Intent(android.provider.Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra("android.provider.extra.APP_PACKAGE", ctx.packageName)
        runCatching { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    }

    /** Posts a system notification for an event when the chosen level allows it. */
    private fun notifyEvent(title: String, severityName: String) {
        val level = ExtrasStore.notifyLevel
        if (level == 0 || levelOf(severityName) > level) return
        val ctx = Store.app
        runCatching {
            val nm = androidx.core.app.NotificationManagerCompat.from(ctx)
            if (!nm.areNotificationsEnabled()) return
            ensureEventChannel(ctx)
            val open = android.app.PendingIntent.getActivity(
                ctx, 1, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                android.app.PendingIntent.FLAG_IMMUTABLE or android.app.PendingIntent.FLAG_UPDATE_CURRENT,
            )
            val n = androidx.core.app.NotificationCompat.Builder(ctx, EVENT_CHANNEL)
                .setSmallIcon(R.drawable.ic_fg)
                .setContentTitle("מגן")
                .setContentText(title)
                .setContentIntent(open)
                .setAutoCancel(true)
                .build()
            try {
                nm.notify(2000 + (title.hashCode() and 0xff), n)
            } catch (_: SecurityException) {
            }
        }
    }

    // ---- partner -------------------------------------------------------------------------------

    /** Called for every event written to the log; sends the partner a short SMS for the serious ones. */
    fun onEvent(type: String, title: String, severityName: String) {
        runCatching { notifyEvent(title, severityName) }
        if (!ExtrasStore.partnerAlerts || ExtrasStore.partnerPhone.isBlank()) return
        val serious = severityName == "CRITICAL" || severityName == "HIGH" || type == "blocking.master" || type == "protection.self"
        if (!serious) return
        val now = SystemClock.elapsedRealtime()
        if (now - (lastAlert[type] ?: -10 * 60_000L) < 10 * 60_000L) return
        lastAlert[type] = now
        sendSms(Store.app, "מגן: $title")
    }

    fun sendSms(ctx: Context, text: String): Boolean {
        val phone = ExtrasStore.partnerPhone
        if (phone.isBlank() || !hasSmsPermission(ctx)) return false
        return try {
            val sms = if (android.os.Build.VERSION.SDK_INT >= 31) ctx.getSystemService(SmsManager::class.java) else @Suppress("DEPRECATION") SmsManager.getDefault()
            sms.sendMultipartTextMessage(phone, null, sms.divideMessage(text), null, null)
            true
        } catch (_: Exception) {
            false
        }
    }

    fun reportText(): String {
        val weekAgo = System.currentTimeMillis() - 7 * 86_400_000L
        val recent = EventLog.events.filter { it.updatedAt >= weekAgo }
        val items = listOf(
            "החסימות" to if (Store.blockingEnabled) "פעילות" else "כבויות",
            "מצב מחויבות" to if (ExtrasStore.commitmentActive()) "פעיל" else "לא פעיל",
            "אירועי אבטחה בשבוע האחרון" to recent.count { it.severity == EventSeverity.CRITICAL || it.severity == EventSeverity.HIGH || it.severity == EventSeverity.MEDIUM }.toString(),
            "אירועים פתוחים" to EventLog.events.count { it.state != EventState.RESOLVED }.toString(),
        ) + recent.filter { it.severity != EventSeverity.LOW }.take(5).map { "אירוע" to it.title }
        return Accountability.reportText(ExtrasStore.partnerName, items)
    }

    fun shareIntent(text: String): Intent = Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text), null)
}
