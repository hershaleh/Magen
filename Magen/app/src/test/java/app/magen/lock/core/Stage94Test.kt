package app.magen.lock.core

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/** Stage 9.4: issue #7 (battery exemption) and the screen-blocking diagnostics. */
class Stage94Test {
    private fun file(rel: String): File {
        var d: File? = File("").absoluteFile
        while (d != null) {
            for (c in listOf(rel, "Magen/$rel", "app/$rel")) File(d, c).takeIf { it.exists() }?.let { return it }
            d = d.parentFile
        }
        throw AssertionError("missing $rel")
    }
    private fun main(n: String) = file("app/src/main/java/app/magen/lock/$n").readText()

    @Test fun everyBatteryButtonUsesTheDirectRequest() {
        val dir = file("app/src/main/java/app/magen/lock")
        val users = dir.walkTopDown().filter { it.isFile && it.extension == "kt" && it.name != "BatteryExemption.kt" }
            .filter { it.readText().contains("ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS") }.map { it.name }.toList()
        assertTrue("the general list is only the fallback inside BatteryExemption: $users", users.isEmpty())
        for (n in listOf("ui/Status.kt", "ui/Guide.kt", "ui/EventLogUi.kt")) assertTrue("$n", main(n).contains("BatteryExemption."))
        assertTrue(main("BatteryExemption.kt").indexOf("requestIntent(ctx)") < main("BatteryExemption.kt").indexOf("listIntent()); true"))
    }
}
