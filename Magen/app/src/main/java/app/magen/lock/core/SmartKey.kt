package app.magen.lock.core

import java.security.MessageDigest
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

/** A place for location-based rules. */
class Place(val name: String, val lat: Double, val lon: Double, val radiusM: Int) {
    fun encode() = listOf(name.replace("|", " "), lat, lon, radiusM).joinToString("|")

    companion object {
        fun decode(s: String): Place? {
            val p = s.split("|")
            if (p.size != 4) return null
            return Place(p[0], p[1].toDoubleOrNull() ?: return null, p[2].toDoubleOrNull() ?: return null, p[3].toIntOrNull() ?: return null)
        }
    }
}

object Geo {
    fun distanceM(lat1: Double, lon1: Double, lat2: Double, lon2: Double): Double {
        val r = 6_371_000.0
        val a1 = Math.toRadians(lat1)
        val a2 = Math.toRadians(lat2)
        val dLat = a2 - a1
        val dLon = Math.toRadians(lon2 - lon1)
        val h = sin(dLat / 2) * sin(dLat / 2) + cos(a1) * cos(a2) * sin(dLon / 2) * sin(dLon / 2)
        return 2 * r * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Inside the place, with a little hysteresis so a reading at the edge does not flip the rule on and off. */
    fun inside(p: Place, lat: Double, lon: Double, wasInside: Boolean): Boolean {
        val d = distanceM(p.lat, p.lon, lat, lon)
        return if (wasInside) d <= p.radiusM * 1.15 else d <= p.radiusM
    }
}

/** What a location rule does while the person is inside its place. */
class PlaceRule(val placeName: String, val blockAllExceptAllowed: Boolean, val allowed: Set<String>, val blocked: Set<String>) {
    fun blocks(pkg: String, essential: Boolean): Boolean {
        if (essential || SelfGuard.isProtected(pkg)) return false
        return if (blockAllExceptAllowed) pkg !in allowed else pkg in blocked
    }

    fun encode() = listOf(placeName.replace("|", " "), if (blockAllExceptAllowed) "1" else "0", allowed.sorted().joinToString(","), blocked.sorted().joinToString(",")).joinToString("|")

    companion object {
        fun decode(s: String): PlaceRule? {
            val p = s.split("|")
            if (p.size != 4) return null
            fun set(x: String) = x.split(",").filter { it.isNotBlank() }.toSet()
            return PlaceRule(p[0], p[1] == "1", set(p[2]), set(p[3]))
        }
    }
}

/** A physical key (an NFC tag). Only a salted hash of its id is stored. */
object KeyTag {
    fun hash(salt: String, tagId: ByteArray): String {
        val md = MessageDigest.getInstance("SHA-256")
        md.update(salt.toByteArray())
        md.update(tagId)
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun matches(salt: String, storedHash: String?, tagId: ByteArray): Boolean {
        if (storedHash.isNullOrEmpty()) return false
        return MessageDigest.isEqual(hash(salt, tagId).toByteArray(), storedHash.toByteArray())
    }
}
