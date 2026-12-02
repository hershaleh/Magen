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
}
