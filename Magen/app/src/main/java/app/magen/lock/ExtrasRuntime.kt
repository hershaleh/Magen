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

    // ---- partner -------------------------------------------------------------------------------

    /** Called for every event written to the log; sends the partner a short SMS for the serious ones. */
    fun onEvent(type: String, title: String, severityName: String) {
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
