package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/** Stage 9.2: scoped parent approval and the public/private pairing. */
class ExtraPolicyTest {
    private val Q = BlockSource.PERSONAL_QUOTA
    private val S = BlockSource.SCHEDULE
    private fun keys(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
    private val kp = keys()
    private val code = Pairing.publicCode(kp.public.encoded)
    private val kid = Pairing.kid(code)
    private val trust = Trust.PublicKey(code)
    private val fpSame: (String, BlockSource) -> String = { p, s -> "$p/$s" }

    private fun request(s: ExtraState = ExtraState(), active: List<BlockSource> = listOf(Q), now: Long = 1_000L, pkg: String = "a.b") =
        ExtraLedger.request(s, pkg, active, 15, "123456789012", now, { "$pkg/$it" }, false)!!

    private fun answer(p: Pending, minutes: Int = p.minutes, key: java.security.PrivateKey = kp.private): String =
        Pairing.approvalText(p.id, minutes, Pairing.sign(key, Pairing.message(kid, p.id, p.pkg, p.source, minutes)))

    // ---- which requests exist at all
    @Test fun onlyQuotaAndScheduleCanBeRequested() {
        assertEquals(Q, ExtraPolicy.requestSource(listOf(Q)))
        assertEquals(S, ExtraPolicy.requestSource(listOf(S, Q)))
        for (x in listOf(BlockSource.SHABBAT, BlockSource.PERMANENT, BlockSource.CUSTOM_RULE)) assertNull(ExtraPolicy.requestSource(listOf(x)))
        assertNull("another protection also blocks: no request that cannot open the app", ExtraPolicy.requestSource(listOf(Q, BlockSource.SHABBAT)))
        assertNull(ExtraPolicy.requestSource(emptyList()))
    }

    @Test fun approvalOfOneSourceNeverLiftsAnother() {
        assertEquals(listOf(S), ExtraPolicy.remaining(listOf(S, Q), setOf(Q)))
        assertEquals(listOf(Q), ExtraPolicy.remaining(listOf(S, Q), setOf(S)))
        assertTrue(ExtraPolicy.remaining(listOf(S, Q), setOf(S, Q)).isEmpty())
        // even a forged covered set cannot lift what is not requestable
        for (x in listOf(BlockSource.SHABBAT, BlockSource.PERMANENT, BlockSource.CUSTOM_RULE)) assertEquals(listOf(x), ExtraPolicy.remaining(listOf(x), setOf(x)))
    }

    @Test fun quotaApprovalDoesNotLiftTheScheduleOfTheSameAppThroughTheEngine() {
        val sched = BlockSchedule((0..6).map { BlockSchedule.Window(it, 0, 1440) })
        val quota = QuotaDef(QuotaPlan(1))
        val d = BlockEngine.decide(AppPolicy(schedule = sched, personalQuota = quota), EvalContext(localMinute = CivilDate.toEpochDay(2026, 11, 1) * 1440, dayOfWeek = 0, personalUsedMs = 10 * 60_000L))
        assertTrue(S in d.sources && Q in d.sources)
        val left = ExtraPolicy.remaining(d.sources, setOf(Q))
        assertEquals(listOf(S), left)
    }

    // ---- redeeming
    @Test fun validApprovalGrantsOnlyThatSourceOfThatAppForTheApprovedMinutes() {
        val (s0, p) = request()
        val (s1, r) = ExtraLedger.redeem(s0, trust, kid, answer(p, 30), 2_000L, fpSame)
        assertEquals(Redeem.OK, r)
        assertEquals(setOf(Q), ExtraLedger.covered(s1, "a.b", 3_000L) { "a.b/$it" })
        assertTrue("another app is not opened", ExtraLedger.covered(s1, "c.d", 3_000L) { "c.d/$it" }.isEmpty())
        assertFalse("the schedule of the same app is not lifted", S in ExtraLedger.covered(s1, "a.b", 3_000L) { "a.b/$it" })
        assertTrue("expires after the approved 30 minutes", ExtraLedger.covered(s1, "a.b", 2_000L + 30 * 60_000L + 1) { "a.b/$it" }.isEmpty())
        assertNull(s1.pending)
    }

    @Test fun approvalCannotBeUsedTwiceOrCopiedToAnotherRequest() {
        val (s0, p) = request()
        val a = answer(p)
        val (s1, _) = ExtraLedger.redeem(s0, trust, kid, a, 2_000L, fpSame)
        assertEquals(Redeem.NO_PENDING, ExtraLedger.redeem(s1, trust, kid, a, 2_500L, fpSame).second)
        // a new request gets a new id; the old answer is for another request
        val (s2, p2) = ExtraLedger.request(s1, "a.b", listOf(Q), 15, "999999999999", 3_000L, { "a.b/$it" }, false)!!
        assertEquals(Redeem.WRONG_REQUEST, ExtraLedger.redeem(s2, trust, kid, a, 3_100L, fpSame).second)
        // the same id after use is refused even if a request reused it
        val (s3, p3) = ExtraLedger.request(s1, "a.b", listOf(Q), 15, p.id, 4_000L, { "a.b/$it" }, false)!!
        assertEquals(Redeem.USED, ExtraLedger.redeem(s3, trust, kid, answer(p3), 4_100L, fpSame).second)
        assertNotNull(p2)
    }

    @Test fun approvalIsBoundToTheAppTheRuleAndTheMinutes() {
        val (s0, p) = request()
        // signed for another app / another source / other minutes than what is claimed
        val other = Pairing.sign(kp.private, Pairing.message(kid, p.id, "evil.app", p.source, 15))
        assertEquals(Redeem.BAD_SIGNATURE, ExtraLedger.redeem(s0, trust, kid, Pairing.approvalText(p.id, 15, other), 2_000L, fpSame).second)
        val otherSrc = Pairing.sign(kp.private, Pairing.message(kid, p.id, p.pkg, S, 15))
        assertEquals(Redeem.BAD_SIGNATURE, ExtraLedger.redeem(s0, trust, kid, Pairing.approvalText(p.id, 15, otherSrc), 2_000L, fpSame).second)
        val sig15 = Pairing.sign(kp.private, Pairing.message(kid, p.id, p.pkg, p.source, 15))
        assertEquals(Redeem.BAD_SIGNATURE, ExtraLedger.redeem(s0, trust, kid, Pairing.approvalText(p.id, 60, sig15), 2_000L, fpSame).second)
    }

    @Test fun forgedAndMalformedApprovalsAreRefusedAndKeepTheRequestOpen() {
        val (s0, p) = request()
        val attacker = keys()
        assertEquals(Redeem.BAD_SIGNATURE, ExtraLedger.redeem(s0, trust, kid, answer(p, key = attacker.private), 2_000L, fpSame).second)
        for (junk in listOf("", "123456", "MAGEN-OK2 ${p.id} 15 zz", "MAGEN-OK2 ${p.id} 15 ${"00".repeat(70)}")) {
            val r = ExtraLedger.redeem(s0, trust, kid, junk, 2_000L, fpSame)
            assertEquals(Redeem.BAD_SIGNATURE, r.second); assertNotNull(r.first.pending)
        }
        assertEquals(Redeem.BAD_MINUTES, ExtraLedger.redeem(s0, trust, kid, answer(p, 600), 2_000L, fpSame).second)
        assertEquals(Redeem.NOT_PAIRED, ExtraLedger.redeem(s0, null, null, answer(p), 2_000L, fpSame).second)
    }

    @Test fun expiredRequestIsRefused() {
        val (s0, p) = request(now = 1_000L)
        val r = ExtraLedger.redeem(s0, trust, kid, answer(p), 1_000L + ExtraPolicy.REQUEST_TTL_MS + 1, fpSame)
        assertEquals(Redeem.EXPIRED, r.second); assertNull(r.first.pending)
    }

    @Test fun editingTheRuleWhileARequestIsPendingMakesTheApprovalUseless() {
        val (s0, p) = request()
        val changed: (String, BlockSource) -> String = { pk, sr -> "$pk/$sr/edited" }
        val (s1, r) = ExtraLedger.redeem(s0, trust, kid, answer(p), 2_000L, changed)
        assertEquals(Redeem.STALE_RULE, r); assertTrue(s1.grants.isEmpty()); assertNull(s1.pending)
        // a grant also stops counting once its rule is edited
        val (s2, _) = ExtraLedger.redeem(s0, trust, kid, answer(p), 2_000L, fpSame)
        assertTrue(ExtraLedger.covered(s2, "a.b", 3_000L) { "a.b/$it/edited" }.isEmpty())
    }

    @Test fun fingerprintChangesWhenTheRuleChanges() {
        fun cfg(min: Int) = RuleConfig(apps = mapOf("a.b" to AppRule(quota = QuotaDef(QuotaPlan(min)))))
        assertEquals(ExtraPolicy.fingerprint(cfg(30), "a.b", Q), ExtraPolicy.fingerprint(cfg(30), "a.b", Q))
        assertTrue(ExtraPolicy.fingerprint(cfg(30), "a.b", Q) != ExtraPolicy.fingerprint(cfg(60), "a.b", Q))
        val withSched = RuleConfig(apps = mapOf("a.b" to AppRule(schedule = BlockSchedule(listOf(BlockSchedule.Window(1, 0, 60))))))
        assertTrue(ExtraPolicy.fingerprint(withSched, "a.b", S) != ExtraPolicy.fingerprint(RuleConfig(), "a.b", S))
    }

    @Test fun stateSurvivesEncodingForARestart() {
        val (s0, p) = request()
        assertEquals(p.encode(), Pending.decode(p.encode())!!.encode())
        val (s1, _) = ExtraLedger.redeem(s0, trust, kid, answer(p), 2_000L, fpSame)
        val g = s1.grants.single()
        assertEquals(g.encode(), Grant.decode(g.encode())!!.encode())
        assertNull(Pending.decode("junk")); assertNull(Grant.decode("a|NOPE|1|x"))
    }

    // ---- pairing
    @Test fun publicCodeRoundTripsAndOnlyVerifies() {
        assertEquals(130, code.length)
        assertNotNull(Pairing.parsePublic(code)); assertNull(Pairing.parsePublic(code.dropLast(2)))
        assertEquals(code, Pairing.parsePair(Pairing.pairText(code)))
        assertEquals(code, Pairing.parsePair(" $code "))
        assertNull(Pairing.parsePair("MAGEN-PAIR2 ${"04" + "00".repeat(64)}x"))
        val sig = Pairing.sign(kp.private, "m")
        assertTrue(Pairing.verify(code, "m", sig)); assertFalse(Pairing.verify(code, "m2", sig))
    }

    @Test fun requestAndApprovalTextsParse() {
        val r = Pairing.Req(kid, "123456789012", 30, S, "com.x.y")
        val back = Pairing.parseRequest(Pairing.requestText("אפליקציה", "חסימת שעות", r))!!
        assertEquals(kid, back.kid); assertEquals("123456789012", back.id); assertEquals(30, back.minutes); assertEquals(S, back.source); assertEquals("com.x.y", back.pkg)
        assertNull(Pairing.parseRequest("MAGEN-REQ2 $kid 123456789012 30 NOPE com.x.y"))
        val a = Pairing.parseApproval(Pairing.approvalText("123456789012", 15, "ab".repeat(35)))!!
        assertEquals(15, a.minutes)
    }

    // ---- re-pairing, revoking, legacy
    @Test fun anotherPartnerKeyCannotApproveAfterRepairing() {
        val (s0, p) = request()
        val other = keys(); val otherCode = Pairing.publicCode(other.public.encoded)
        // the child now trusts the new key; an approval from the old key is refused
        val r = ExtraLedger.redeem(s0, Trust.PublicKey(otherCode), Pairing.kid(otherCode), answer(p), 2_000L, fpSame)
        assertEquals(Redeem.BAD_SIGNATURE, r.second)
    }

    @Test fun legacyPairingStillWorksForItsOwnRequestsAndOnlyThose() {
        val secret = Accountability.newSecret()
        val (s0, p) = ExtraLedger.request(ExtraState(), "a.b", listOf(Q), 15, "12345678", 1_000L, { "a.b/$it" }, true)!!
        val ok = Accountability.answer(secret, p.id, p.minutes)
        assertEquals(Redeem.BAD_SIGNATURE, ExtraLedger.redeem(s0, Trust.Legacy(secret), null, "000000", 2_000L, fpSame).second)
        val (s1, r) = ExtraLedger.redeem(s0, Trust.Legacy(secret), null, ok, 2_000L, fpSame)
        assertEquals(Redeem.OK, r)
        assertEquals(setOf(Q), ExtraLedger.covered(s1, "a.b", 2_500L) { "a.b/$it" })
        // a legacy answer can not satisfy a public-key request
        val (s2, p2) = request()
        assertEquals(Redeem.BAD_SIGNATURE, ExtraLedger.redeem(s2, Trust.Legacy(secret), null, Accountability.answer(secret, p2.id, p2.minutes), 2_000L, fpSame).second)
    }

    @Test fun upgradeNeedsTheOldSecretAndIsPublic() {
        val secret = Accountability.newSecret()
        val text = Pairing.upgradeText(secret, code)
        assertEquals(code, Pairing.parseUpgrade(text, secret))
        assertNull("another secret cannot upgrade", Pairing.parseUpgrade(text, Accountability.newSecret()))
        assertNull(Pairing.parseUpgrade(text.replace("MAGEN-UPG2 ", "MAGEN-UPG2 04"), secret))
        assertFalse("the text carries no secret", text.contains(secret.replace("-", "")))
    }

    // Superseded in stage 9.3: the public debug key is no longer used for release (see Stage93Test for the signing checks).
    @Test fun releaseBuildIsNotDebuggableAndDoesNotUseTheDebugKey() {
        var d: java.io.File? = java.io.File("").absoluteFile
        var g: String? = null
        while (d != null && g == null) { listOf("build.gradle.kts", "app/build.gradle.kts", "Magen/app/build.gradle.kts").map { java.io.File(d, it) }.firstOrNull { it.exists() && it.readText().contains("buildTypes") }?.let { g = it.readText() }; d = d.parentFile }
        val rel = g!!.substringAfter("release {").substringBefore("}")
        assertTrue(rel.contains("isDebuggable = false"))
        assertFalse(rel.contains("getByName(\"debug\")"))
    }
}
