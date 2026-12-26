package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.security.KeyPairGenerator
import java.security.spec.ECGenParameterSpec

/** Stage 9.3: signing pipeline, request scope, verified pairing, requests for apps that Device Owner suspended. */
class Stage93Test {
    private val Q = BlockSource.PERSONAL_QUOTA
    private val S = BlockSource.SCHEDULE
    private val pkg = "com.example.a"

    private fun file(rel: String): File {
        var d: File? = File("").absoluteFile
        while (d != null) {
            for (c in listOf(rel, "Magen/$rel", "app/$rel")) File(d, c).takeIf { it.exists() }?.let { return it }
            d = d.parentFile
        }
        throw AssertionError("missing $rel")
    }
    private fun main(n: String) = file("app/src/main/java/app/magen/lock/$n").readText()
    private fun workflow() = file(".github/workflows/build.yml").readText().let { it }
    private fun job(name: String): String {
        val w = workflow()
        val start = w.indexOf("\n  $name:\n"); assertTrue("job $name", start >= 0)
        val rest = w.substring(start + 1)
        val next = Regex("\n  [a-z-]+:\n").find(rest.substring(4))
        return if (next == null) rest else rest.substring(0, next.range.first + 4)
    }

    // ---- 1. signing ----------------------------------------------------------------------------------
    @Test fun releaseIsSignedOnlyWithAPrivateKeyFromTheEnvironment() {
        val g = file("app/build.gradle.kts").readText()
        val rel = g.substringAfter("buildTypes {").substringBefore("compileOptions")
        assertTrue(rel.contains("isDebuggable = false"))
        assertTrue(rel.contains("signingConfigs.findByName(\"release\")"))
        assertFalse("release never refers to the debug key", rel.contains("getByName(\"debug\")"))
        assertTrue(g.contains("System.getenv(name)"))
        assertTrue("fails loudly rather than falling back", g.contains("Magen never signs a release with the public debug key"))
        // the only literal password in the build file is the public debug key's
        assertEquals(1, Regex("storePassword = \"").findAll(g).count())
    }

    @Test fun noPrivateSigningDataIsInTheRepository() {
        val root = file("settings.gradle.kts").parentFile.parentFile
        val bad = root.walkTopDown().filter { it.isFile && !it.path.contains("/.git/") && !it.path.contains("/build/") }
            .filter { it.extension in setOf("jks", "keystore", "p12", "pfx") && it.name != "magen-debug.keystore" }.toList()
        assertTrue("unexpected key files: $bad", bad.isEmpty())
        val ignore = File(file("settings.gradle.kts").parentFile, ".gitignore").takeIf { it.exists() }?.readText().orEmpty()
        assertTrue(ignore.contains("*.jks"))
    }

    @Test fun workflowSecretsAreUsedOnlyByTheReleaseBuildAndNeverOnPullRequests() {
        val w = workflow()
        assertFalse("no pull_request_target", w.contains("pull_request_target"))
        assertFalse("no pull_request trigger: a fork cannot run this workflow with our secrets", Regex("\\n\\s+pull_request:").containsMatchIn(w))
        val use = Regex("\\$\\{\\{\\s*secrets\\.")
        assertEquals("secrets appear only in the release build job", use.findAll(w).count(), use.findAll(job("release-build")).count())
        assertTrue(use.findAll(w).count() >= 4)
        assertFalse(Regex("\\$\\{\\{\\s*secrets\\.").containsMatchIn(job("release-selftest")))
        val rb = job("release-build")
        assertTrue(rb.contains("Release signing secrets are missing") && rb.contains("exit 1"))
        assertTrue(rb.contains("::add-mask::"))
        assertFalse("secrets are never echoed", Regex("echo[^\\n]*\\\$KS\\b|echo \"\\\$KP\"|echo \"\\\$KSP\"").containsMatchIn(rb.replace("echo \"MAGEN", "")))
        assertTrue("the keystore lives in the runner temp dir, outside the artifacts", rb.contains("\$RUNNER_TEMP/release.jks"))
        assertTrue(job("release").contains("release-build"))
        assertTrue("the build is checked not to be signed with the public key", rb.contains("signed with the public debug key"))
    }

    // ---- 2. request scope ---------------------------------------------------------------------------
    @Test fun noRequestWhileAnotherProtectionAlsoBlocks() {
        assertEquals(Q, ExtraPolicy.requestSource(listOf(Q), false))
        assertNull(ExtraPolicy.requestSource(listOf(Q), true))
        assertNull(ExtraPolicy.requestSource(listOf(S, BlockSource.SHABBAT), false))
    }

    @Test fun oneCentralDecisionDrivesEveryEnforcer() {
        assertTrue(main("GuardService.kt").contains("ExtrasStore.remainingSources(pkg, d.sources)"))
        assertTrue(main("AppSuspender.kt").contains("ExtrasStore.remainingSources(pkg, sources)"))
        assertTrue(main("ExtraEligibility.kt").contains("ExtrasStore.remainingSources(pkg, active)"))
        // web filter, screen/component rules, video and OCR content scanning never consult approvals
        for (n in listOf("ScreenGuard.kt", "VisualReader.kt", "MagenVpnService.kt", "DnsFilter.kt")) {
            val f = runCatching { file("app/src/main/java/app/magen/lock/$n").readText() }.getOrNull() ?: continue
            assertFalse("$n must not be liftable by extra time", f.contains("remainingSources") || f.contains("coveredSources"))
        }
        val g = main("GuardService.kt")
        val web = g.substringAfter("private fun scanWeb").substringBefore("private fun ")
        assertFalse(web.contains("remainingSources") || web.contains("coveredSources") || web.contains("hasExtra"))
        val video = g.substringAfter("private fun scanVideo").substringBefore("private fun ")
        assertFalse(video.contains("remainingSources") || video.contains("coveredSources") || video.contains("hasExtra"))
    }

    // ---- 3. pairing verification --------------------------------------------------------------------
    private fun code() = Pairing.publicCode(KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair().public.encoded)

    @Test fun shortCodeIsStableTwelveDigitsAndKeyDependent() {
        val a = code(); val b = code()
        assertTrue(Regex("\\d{4}-\\d{4}-\\d{4}").matches(Pairing.sas(a)))
        assertEquals(Pairing.sas(a), Pairing.sas(a.uppercase()))
        assertTrue("a swapped key shows a different code", Pairing.sas(a) != Pairing.sas(b))
        assertTrue(Pairing.sameSas(Pairing.sas(a), Pairing.sas(a).replace("-", " ")))
        assertFalse(Pairing.sameSas(Pairing.sas(a), Pairing.sas(b)))
        assertFalse(Pairing.sameSas("1234", "1234"))
        assertFalse(Pairing.sameSas("", ""))
    }

    @Test fun pairingIsStoredOnlyAfterAMatchingCodeAndNeverDuringACommitment() {
        val e = main("ExtrasStore.kt")
        val body = e.substringAfter("fun pairWithPublicKey").substringBefore("fun upgradeLegacy")
        assertTrue(body.indexOf("sameSas") in 0 until body.indexOf("partnerKey = code"))
        assertTrue(body.indexOf("commitmentActive()") in 0 until body.indexOf("partnerKey = code"))
        val ui = file("app/src/main/java/app/magen/lock/ui/ExtrasScreens.kt").readText()
        assertTrue("the screen needs an explicit confirmation step", ui.contains("הקוד זהה אצל השותף, צמד") && ui.contains("הקוד זהה אצל הילד, אשר צימוד"))
        val pk = main("ParentKeys.kt")
        assertTrue("an unconfirmed pairing signs nothing", pk.substringAfter("fun approve").contains("it.confirmed"))
    }

    // ---- 4. a suspended app, end to end on the enforcer ----------------------------------------------
    private class Api : SuspendApi {
        val suspended = HashSet<String>()
        override fun isInstalled(pkg: String) = true
        override fun setSuspended(pkgs: List<String>, suspended: Boolean): List<String> { if (suspended) this.suspended += pkgs else this.suspended -= pkgs.toSet(); return emptyList() }
        override fun isSuspended(pkg: String): Boolean? = pkg in suspended
    }

    @Test fun approvalReleasesOnlyTheApprovedSourceAndOnlyForTheApprovedTime() {
        val pair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()
        val pub = Pairing.publicCode(pair.public.encoded); val kid = Pairing.kid(pub)
        val api = Api(); val enf = AppEnforcer(api, emptySet()) { true }
        var st = ExtraState(); var now = 1_000L
        val fp: (String, BlockSource) -> String = { p, s -> "$p/$s" }
        fun sync(active: Map<String, List<BlockSource>>): List<String> {
            val desired = active.mapNotNull { (p, src) -> ExtraPolicy.remaining(src, ExtraLedger.covered(st, p, now) { fp(p, it) }).takeIf { it.isNotEmpty() }?.let { p to it } }.toMap()
            enf.sync(desired, { false }, SuspendCapability.ok(), true, active.keys)
            return api.suspended.sorted()
        }
        fun approve(id: String, minutes: Int, src: BlockSource): Redeem {
            val sig = Pairing.sign(pair.private, Pairing.message(kid, id, pkg, src, minutes))
            val r = ExtraLedger.redeem(st, Trust.PublicKey(pub), kid, Pairing.approvalText(id, minutes, sig), now, fp); st = r.first; return r.second
        }
        val active = mapOf(pkg to listOf(S, Q), "com.example.b" to listOf(Q))
        assertEquals(listOf(pkg, "com.example.b"), sync(active))
        // the request for the first reason (schedule), from the suspended-apps list
        val rem = ExtraPolicy.remaining(active.getValue(pkg), emptySet())
        val src1 = ExtraPolicy.requestSource(rem)!!; assertEquals(S, src1)
        st = ExtraLedger.request(st, pkg, rem, 15, "111111111111", now, { fp(pkg, it) }, false)!!.first
        assertEquals("not released before a valid approval", listOf(pkg, "com.example.b"), sync(active))
        assertEquals(Redeem.OK, approve("111111111111", 15, S))
        assertEquals("the quota still blocks, and the other app is untouched", listOf(pkg, "com.example.b"), sync(active))
        // second request: only the remaining reason
        val rem2 = ExtraPolicy.remaining(active.getValue(pkg), ExtraLedger.covered(st, pkg, now) { fp(pkg, it) })
        assertEquals(listOf(Q), rem2)
        st = ExtraLedger.request(st, pkg, rem2, 10, "222222222222", now, { fp(pkg, it) }, false)!!.first
        assertEquals(Redeem.OK, approve("222222222222", 10, Q))
        assertEquals("only the approved app is released", listOf("com.example.b"), sync(active))
        now += 11 * 60_000L
        assertEquals("the shorter approval ended: suspended again for its own reason", listOf(pkg, "com.example.b"), sync(active).let { it })
        assertNotNull(st)
    }
}
