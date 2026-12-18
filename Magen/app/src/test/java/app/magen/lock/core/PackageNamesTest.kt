package app.magen.lock.core

import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The exclusion must not rest on a guessed package name. This reads the real Gradle and source files and fails
 * when a package id, a flavor or a suffix changes without SelfGuard being updated.
 */
class PackageNamesTest {
    private fun find(vararg rel: String): File? =
        rel.flatMap { listOf(File(it), File("..", it), File("../..", it), File("Magen", it)) }.firstOrNull { it.exists() }

    private fun text(vararg rel: String): String =
        (find(*rel) ?: throw AssertionError("not found: ${rel.toList()} from ${File(".").absolutePath}")).readText()

    private val appGradle by lazy { text("build.gradle.kts", "app/build.gradle.kts") }
    private val keeperGradle by lazy { text("keeper/build.gradle.kts", "../keeper/build.gradle.kts") }

    private fun applicationId(gradle: String) = Regex("""applicationId\s*=\s*"([^"]+)"""").find(gradle)?.groupValues?.get(1)

    @Test
    fun theMagenApplicationIdIsTheOneSelfGuardKnows() {
        assertEquals(SelfGuard.DEFAULT_PACKAGE, applicationId(appGradle))
    }

    @Test
    fun theKeeperApplicationIdIsTheOneSelfGuardKnows() {
        assertEquals(SelfGuard.KEEPER_PACKAGE, applicationId(keeperGradle))
    }

    @Test
    fun noBuildVariantChangesAPackageIdWithoutSelfGuardBeingUpdated() {
        for ((name, g) in listOf("app" to appGradle, "keeper" to keeperGradle)) {
            assertFalse("$name has an applicationIdSuffix: update SelfGuard.keeperPackage()", g.contains("applicationIdSuffix"))
            assertFalse("$name defines product flavors: check their application ids", g.contains("productFlavors"))
            assertEquals("$name has exactly one applicationId", 1, Regex("applicationId\\s*=").findAll(g).count())
        }
    }

    @Test
    fun theSourceConstantForTheKeeperMatches() {
        val keeperKt = text("src/main/java/app/magen/lock/Keeper.kt", "app/src/main/java/app/magen/lock/Keeper.kt")
        val pkg = Regex("""PKG\s*=\s*"([^"]+)"""").find(keeperKt)?.groupValues?.get(1)
        assertEquals(SelfGuard.KEEPER_PACKAGE, pkg)
    }

    @Test
    fun theMagenManifestDoesNotOverrideThePackage() {
        val manifest = text("src/main/AndroidManifest.xml", "app/src/main/AndroidManifest.xml")
        assertFalse(manifest.contains("sharedUserId"))
        assertTrue("namespace declared in Gradle, not in a manifest package attribute", !Regex("""<manifest[^>]*\spackage=""").containsMatchIn(manifest))
    }
}
