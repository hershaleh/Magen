package app.magen.lock.core

/** A decision that is either allowed or refused with a reason the person can read. Never a silent success. */
sealed class Verdict {
    object Allowed : Verdict()
    class Refused(val reason: String) : Verdict()

    val ok: Boolean get() = this is Allowed
}

/**
 * Staged release (spec: never lock the phone with no way back). Giving up Device Owner is the last step: it is
 * allowed only when every restriction Magen set has been removed AND that was checked afterwards. An unknown state
 * (a check that failed or returned nothing) is treated as "restrictions may remain" and refuses.
 */
object ReleaseGate {
    /**
     * @param restrictionsRemaining keys Android still reports as active, or null when the check itself failed
     * @param uninstallBlockCleared Android no longer blocks uninstalling Magen, or null when unknown
     * @param controlPackagesRemaining packages still protected from user control, or null when unknown
     */
    fun mayGiveUpOwner(
        restrictionsRemaining: List<String>?,
        uninstallBlockCleared: Boolean?,
        controlPackagesRemaining: List<String>?,
    ): Verdict = when {
        restrictionsRemaining == null -> Verdict.Refused("Could not read which restrictions are still active, so Device Owner was kept.")
        restrictionsRemaining.isNotEmpty() ->
            Verdict.Refused("Restrictions are still active (${restrictionsRemaining.joinToString()}), so Device Owner was kept.")
        uninstallBlockCleared == null -> Verdict.Refused("Could not verify the uninstall block, so Device Owner was kept.")
        uninstallBlockCleared == false -> Verdict.Refused("Android still blocks uninstalling Magen, so Device Owner was kept.")
        controlPackagesRemaining == null -> Verdict.Refused("Could not verify the protected-package list, so Device Owner was kept.")
        controlPackagesRemaining.isNotEmpty() -> Verdict.Refused("Packages are still protected from user control, so Device Owner was kept.")
        else -> Verdict.Allowed
    }
}

/**
 * A strong protection (one that limits the person or the ability to manage the phone) may be switched on only
 * while a recovery path exists. Without it the person would have no defined way to lift the protection.
 */
object ProtectionGate {
    /**
     * @param ownerReleasable Magen can give up its own authority (it is the owner or admin and its release path works)
     * @param credentialSetNeedsRecovery a code is set, so a lost code must have a recovery code or partner path
     * @param hasRecoveryCode a recovery code exists
     * @param hasPartnerPath an accountability partner can approve a release
     * @param selfExcluded Magen itself is excluded from every restriction (always true while [SelfGuard] is active)
     */
    fun mayEnableStrongProtection(
        ownerReleasable: Boolean,
        credentialSetNeedsRecovery: Boolean,
        hasRecoveryCode: Boolean,
        hasPartnerPath: Boolean,
        selfExcluded: Boolean = true,
    ): Verdict = when {
        !selfExcluded -> Verdict.Refused("Magen is not excluded from its own restrictions.")
        !ownerReleasable -> Verdict.Refused("There is no working way to release the protection.")
        credentialSetNeedsRecovery && !hasRecoveryCode && !hasPartnerPath ->
            Verdict.Refused("A code is set but there is no recovery code or partner, so a forgotten code could not be recovered.")
        else -> Verdict.Allowed
    }
}

/** What the person asked for versus what Android reports, kept apart so a difference is visible and never hidden. */
class EnforcementReport(
    val desired: Map<String, Boolean>,
    /** Restriction keys Android reports as active, or null when the state could not be read. */
    val actual: Set<String>?,
) {
    /** Desired but not active. */
    val missing: List<String> =
        if (actual == null) emptyList() else desired.filter { it.value && it.key !in actual }.keys.sorted()

    /** Active although not desired (a leftover that must be cleaned up). */
    val leftover: List<String> =
        if (actual == null) emptyList() else desired.filter { !it.value && it.key in actual }.keys.sorted()

    /** The state could not be read, so nothing can be claimed. */
    val unknown: Boolean get() = actual == null

    /** Success may be shown only when the state was read and matches exactly. */
    val inSync: Boolean get() = !unknown && missing.isEmpty() && leftover.isEmpty()

    fun describe(): String = when {
        unknown -> "state unknown"
        inSync -> "in sync"
        else -> "missing=${missing.joinToString()} leftover=${leftover.joinToString()}"
    }
}
