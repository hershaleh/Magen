package app.magen.lock.core

/**
 * Central, mandatory self-protection: Magen (and its Keeper companion) can never be the target of any blocking,
 * locking, quota, schedule, Shabbat, focus, place, video or web rule. The exclusion is enforced in code at every
 * place where a package can enter a rule and again at the moment of enforcement, so it does not depend on the
 * person remembering not to add Magen to a list, and an imported backup, a group, a catalogue entry or a future
 * component cannot bypass it.
 *
 * Pure Kotlin on purpose (no Android types) so the rule is unit-tested on the JVM.
 */
object SelfGuard {
    const val DEFAULT_PACKAGE = "app.magen.lock"
    const val KEEPER_PACKAGE = "app.magen.keeper"

    /** Magen's own package. Set once at start-up from the running application; the default matches the release id. */
    @Volatile
    var packageName: String = DEFAULT_PACKAGE

    /**
     * The Keeper's package for the build that is running. A build variant that adds an applicationIdSuffix to Magen
     * (for example ".debug") is assumed to add the same suffix to the Keeper, so the match never depends on one
     * hard-coded name. The release name is always protected as well.
     */
    fun keeperPackage(): String {
        val suffix = if (packageName.startsWith(DEFAULT_PACKAGE)) packageName.removePrefix(DEFAULT_PACKAGE) else ""
        return KEEPER_PACKAGE + suffix
    }

    /** Every package that must never be restricted: Magen itself and the Keeper that can take over Device Owner. */
    fun protectedPackages(): Set<String> = setOf(packageName, keeperPackage(), KEEPER_PACKAGE)

    fun isProtected(pkg: String?): Boolean = pkg != null && (pkg == packageName || pkg == KEEPER_PACKAGE || pkg == keeperPackage())

    /** [pkg] without surrounding blanks is what a rule would see; compare that, never the raw text. */
    fun isProtectedLoose(pkg: String?): Boolean = isProtected(pkg?.trim())

    fun <T> withoutProtected(m: Map<String, T>): Map<String, T> =
        if (m.keys.none { isProtectedLoose(it) }) m else m.filterKeys { !isProtectedLoose(it) }

    fun withoutProtected(s: Set<String>): Set<String> =
        if (s.none { isProtectedLoose(it) }) s else s.filterNot { isProtectedLoose(it) }.toSet()

    fun withoutProtected(l: List<String>): List<String> = l.filterNot { isProtectedLoose(it) }

    /** True when a request to restrict [pkg] must be refused (the caller reports it instead of pretending it worked). */
    fun refuses(pkg: String?): Boolean = isProtectedLoose(pkg)
}
