package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdateCheckTest {
    @Test fun parsesTag() {
        assertEquals(42, UpdateCheck.codeFromTag("build-42"))
        assertEquals(7, UpdateCheck.codeFromTag(" build-7 "))
        assertNull(UpdateCheck.codeFromTag("v1.2"))
        assertNull(UpdateCheck.codeFromTag("build-"))
        assertNull(UpdateCheck.codeFromTag(null))
    }

    @Test fun comparesVersions() {
        assertTrue(UpdateCheck.isNewer(10, 9))
        assertFalse(UpdateCheck.isNewer(9, 9))
        assertFalse(UpdateCheck.isNewer(null, 9))
    }

    @Test fun trustsOnlyGithubReleaseApks() {
        assertTrue(UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Magen/releases/download/build-5/Magen.apk"))
        assertFalse(UpdateCheck.isTrustedApkUrl("http://github.com/x/releases/download/b/Magen.apk"))
        assertFalse(UpdateCheck.isTrustedApkUrl("https://evil.example/releases/download/b/Magen.apk"))
        assertFalse(UpdateCheck.isTrustedApkUrl("https://github.com/x/releases/download/b/Magen.zip"))
        assertFalse(UpdateCheck.isTrustedApkUrl(null))
    }

    @Test fun onlyThisProjectsReleaseDownloadsAreTrusted() {
        val ok = "https://github.com/hershaleh/Magen/releases/download/build-5/Magen.apk"
        assertTrue(UpdateCheck.isTrustedApkUrl(ok))
        assertFalse("other owner", UpdateCheck.isTrustedApkUrl("https://github.com/evil/Magen/releases/download/build-5/Magen.apk"))
        assertFalse("other repo", UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Other/releases/download/build-5/Magen.apk"))
        assertFalse("userinfo trick", UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Magen/releases/download/@evil.example/x.apk"))
        assertFalse("query", UpdateCheck.isTrustedApkUrl("$ok?x=1"))
        assertFalse("traversal", UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Magen/releases/download/../../../x.apk"))
        assertFalse("not the download path", UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Magen/raw/main/Magen.apk"))
        assertFalse("host suffix", UpdateCheck.isTrustedApkUrl("https://github.com.evil.example/hershaleh/Magen/releases/download/b/Magen.apk"))
        assertFalse("empty name", UpdateCheck.isTrustedApkUrl("https://github.com/hershaleh/Magen/releases/download/.apk"))
    }

    @Test fun signerCheckFailsClosedWhenEitherSideIsUnknown() {
        assertTrue(UpdateCheck.sameSigner(setOf("a"), setOf("a")))
        assertTrue("rotation lineage that includes ours", UpdateCheck.sameSigner(setOf("a"), setOf("a", "b")))
        assertFalse("different key", UpdateCheck.sameSigner(setOf("a"), setOf("b")))
        assertFalse("downloaded unknown", UpdateCheck.sameSigner(setOf("a"), emptySet()))
        assertFalse("installed unknown", UpdateCheck.sameSigner(emptySet(), setOf("a")))
        assertFalse("both unknown", UpdateCheck.sameSigner(emptySet(), emptySet()))
        assertFalse("not all of ours", UpdateCheck.sameSigner(setOf("a", "b"), setOf("a")))
    }
}
