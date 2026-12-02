package app.magen.lock.core

import org.junit.Assert.*
import org.junit.Test

class ExtrasTest {
    private val min = 60_000L

    @Test fun focusBlocksUnlessAllowedOrEssential() {
        val s = FocusSession(0, 60 * min, setOf("a"))
        assertTrue(Focus.blocks(s, 10 * min, "b", false))
        assertFalse(Focus.blocks(s, 10 * min, "a", false))
        assertFalse(Focus.blocks(s, 10 * min, "b", true))
        assertFalse(Focus.blocks(s, 61 * min, "b", false))
    }

    @Test fun pomodoroBreaksDoNotBlock() {
        val s = FocusSession(0, 200 * min, emptySet(), 25, 5)
        assertEquals(FocusPhase.WORK, Focus.state(s, 24 * min).phase)
        assertEquals(FocusPhase.BREAK, Focus.state(s, 26 * min).phase)
        assertFalse(Focus.blocks(s, 26 * min, "x", false))
        assertTrue(Focus.blocks(s, 31 * min, "x", false))
        assertEquals(2, Focus.state(s, 31 * min).round)
    }

    @Test fun focusEncodeRoundTrip() {
        val s = FocusSession(5, 99, setOf("b", "a"), 25, 5)
        val d = FocusSession.decode(s.encode())!!
        assertEquals(99L, d.endMs); assertEquals(setOf("a", "b"), d.allowed); assertEquals(25, d.workMin)
        assertNull(FocusSession.decode("garbage"))
    }

    @Test fun commitmentNeverShortens() {
        val now = 1_000L
        assertEquals(5_000L, Commitment.next(5_000L, 3_000L, now))
        assertEquals(9_000L, Commitment.next(5_000L, 9_000L, now))
        assertTrue(Commitment.next(0, Long.MAX_VALUE, now) <= now + 90 * 86_400_000L)
        assertTrue(Commitment.isActive(2_000, 1_000)); assertFalse(Commitment.isActive(1_000, 1_000))
    }

    @Test fun webFilterHostsAndMatching() {
        assertEquals("example.com", WebFilter.hostOf("https://www.example.com/a?b=1"))
        assertEquals("example.com", WebFilter.hostOf("m.example.com"))
        assertNull(WebFilter.hostOf("search words here"))
        assertNull(WebFilter.hostOf("localhost"))
        assertTrue(WebFilter.blocked("https://sub.bad.com/x", setOf("bad.com"), emptySet()))
        assertFalse(WebFilter.blocked("notbad.com", setOf("bad.com"), emptySet()))
        assertTrue(WebFilter.blocked("some-casino-site.com", emptySet(), setOf(WebFilter.Category.GAMBLING)))
        assertFalse(WebFilter.blocked("some-casino-site.com", emptySet(), emptySet()))
        assertTrue(WebFilter.isUrlBarId("org.x.y:id/url_bar"))
        assertTrue(WebFilter.isFilteringDns("hostname", "family.adguard-dns.com"))
        assertFalse(WebFilter.isFilteringDns("opportunistic", null))
    }

    @Test fun geoHysteresis() {
        val p = Place("home", 32.0, 34.8, 100)
        assertEquals(0.0, Geo.distanceM(32.0, 34.8, 32.0, 34.8), 0.01)
        assertTrue(Geo.inside(p, 32.0, 34.8, false))
        // about 111 m north: outside when arriving, still inside when already inside (115 m)
        assertFalse(Geo.inside(p, 32.001, 34.8, false))
        assertTrue(Geo.inside(p, 32.001, 34.8, true))
        assertEquals(p.name, Place.decode(p.encode())!!.name)
    }

    @Test fun placeRuleAndKey() {
        val r = PlaceRule("work", true, setOf("maps"), emptySet())
        assertTrue(r.blocks("game", false)); assertFalse(r.blocks("maps", false)); assertFalse(r.blocks("game", true))
        assertEquals(setOf("maps"), PlaceRule.decode(r.encode())!!.allowed)
        val id = byteArrayOf(1, 2, 3, 4)
        val h = KeyTag.hash("salt", id)
        assertTrue(KeyTag.matches("salt", h, id)); assertFalse(KeyTag.matches("salt", h, byteArrayOf(9)))
        assertFalse(KeyTag.matches("salt", null, id))
    }

    @Test fun moreTimeAnswers() {
        val secret = Accountability.newSecret()
        val a = Accountability.answer(secret, "12345678", 15)
        assertEquals(6, a.length)
        assertEquals(a, Accountability.answer(secret.lowercase(), "12345678", 15))
        assertNotEquals(a, Accountability.answer(secret, "12345678", 30))
        assertTrue(Accountability.verify(secret, "12345678", 15, a, emptySet()))
        assertFalse(Accountability.verify(secret, "12345678", 15, a, setOf("12345678")))
        assertFalse(Accountability.verify(secret, "12345678", 15, "000000x", emptySet()))
        val req = Accountability.parseRequest(Accountability.requestText(Accountability.Request("12345678", "App", 15)))!!
        assertEquals("12345678", req.nonce); assertEquals(15, req.minutes)
    }
}
