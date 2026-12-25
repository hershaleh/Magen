package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Stage 9.1: every AccessibilityNodeInfo obtained in the service is released (API < 33) on all paths. */
class NodeReleaseTest {
    private fun src(name: String): String {
        var d: File? = File("").absoluteFile
        while (d != null) {
            for (c in listOf("src/main/java/app/magen/lock/$name", "app/src/main/java/app/magen/lock/$name", "Magen/app/src/main/java/app/magen/lock/$name")) {
                val f = File(d, c); if (f.exists()) return f.readText()
            }
            d = d.parentFile
        }
        throw AssertionError("missing $name")
    }

    @Test fun onlyTheReleasingHelperCallsGetChildInTheService() {
        val g = src("GuardService.kt")
        assertEquals("one getChild, inside eachChild", 1, Regex("getChild\\(").findAll(g).count())
        assertTrue(g.substringAfter("fun AccessibilityNodeInfo.eachChild").substringBefore("}\n    }").contains("finally { releaseNode(c) }"))
    }

    @Test fun everyRootReadIsReleasedInFinally() {
        val g = src("GuardService.kt")
        val roots = Regex("rootInActiveWindow").findAll(g).count()
        // fun rootPackage, showCapturePanel, scanWeb, scanVideo, scanPlay, scanSettings, scanInstaller
        assertEquals(7, roots)
        assertTrue(g.contains("finally { releaseNode(root) }"))
        assertFalse("no unreleased inline package read", g.contains("rootInActiveWindow?.packageName"))
        val sg = src("ScreenGuard.kt")
        assertTrue(sg.contains("finally { svc.releaseNode(root) }"))
        assertTrue(sg.contains("finally { svc.releaseNode(c) }"))
    }

    @Test fun releaseIsOnlyBeforeApi33() {
        assertTrue(src("GuardService.kt").contains("if (Build.VERSION.SDK_INT < 33) runCatching { n.recycle() }"))
    }

    @Test fun traversalsStayBounded() {
        val g = src("GuardService.kt")
        assertTrue(g.contains("count++ > 700 || depth > 25"))
        assertTrue(g.contains("count++ > 500 || depth > 22"))
        assertTrue(g.contains("count++ > 900 || depth > 28"))
        assertTrue(g.contains("VIDEO_SCAN_MS"))
        assertTrue(src("ScreenGuard.kt").contains("nodes.size >= MAX_NODES || depth > MAX_DEPTH"))
    }
}
