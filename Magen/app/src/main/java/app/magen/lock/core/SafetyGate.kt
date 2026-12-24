package app.magen.lock.core

/** A decision that is either allowed or refused with a reason the person can read. Never a silent success. */
sealed class Verdict {
    object Allowed : Verdict()
    class Refused(val reason: String) : Verdict()

    val ok: Boolean get() = this is Allowed
}

/**
 * What was read from Android after the restrictions were cleared. Every field is either a real reading or null
 * ("could not be read"). Nothing here is assumed.
 *
 * @param restrictionsRemaining keys Android reports as active, or null when the reading failed
 * @param combinedOnly true on Android 6 (API 23): Android exposes only the combined restrictions of every admin, so a
 *   remaining key cannot be attributed to Magen. An empty reading is still a real proof that none of Magen's remain.
 * @param uninstallBlockCleared Android no longer blocks uninstalling Magen, or null when unknown
 * @param controlPackagesRemaining packages still protected from user control, or null when unknown
 * @param suspendedRemaining apps Magen suspended that Android still reports as suspended, or null when unknown
 */
class ReleaseFacts(
    val restrictionsRemaining: List<String>?,
    val combinedOnly: Boolean,
    val uninstallBlockCleared: Boolean?,
    val controlPackagesRemaining: List<String>?,
    val suspendedRemaining: List<String>?,
)

/**
 * Staged release (spec 6.1: never give up Device Owner while a restriction may remain, and say which remain).
 * Giving up Device Owner is the last step: it is allowed only when every restriction Magen set has been removed AND
 * that was read back afterwards. An unknown state (a reading that failed) is treated as "restrictions may remain".
 */
object ReleaseGate {
    /**
     * True when reading a restriction back right after clearing it proves a failure of Magen's own clearing: only
     * where Android reports this admin's restrictions (API 24+). On API 23 only the combined list is readable, so a
     * key that is still set may be another admin's; it is not a failure here and [mayGiveUpOwner] decides later.
     */
    fun clearReadbackFailed(stillActive: Boolean, combinedOnly: Boolean): Boolean = stillActive && !combinedOnly

    fun mayGiveUpOwner(f: ReleaseFacts): Verdict {
        val remaining = f.restrictionsRemaining
        return when {
            remaining == null -> Verdict.Refused("לא ניתן היה לקרוא אילו הגבלות עדיין פעילות, ולכן Device Owner נשמר.")
            remaining.isNotEmpty() && f.combinedOnly ->
                Verdict.Refused(
                    "באנדרואיד 6 אפשר לקרוא רק את ההגבלות המשולבות של כל המנהלים, ולא לדעת אילו מהן של מגן. " +
                        "עדיין פעילות: ${remaining.joinToString()}. Device Owner נשמר עד שכולן יוסרו.",
                )
            remaining.isNotEmpty() ->
                Verdict.Refused("עדיין פעילות הגבלות (${remaining.joinToString()}), ולכן Device Owner נשמר.")
            f.uninstallBlockCleared == null -> Verdict.Refused("לא ניתן לאמת את חסימת ההסרה, ולכן Device Owner נשמר.")
            f.uninstallBlockCleared == false -> Verdict.Refused("אנדרואיד עדיין חוסם הסרה של מגן, ולכן Device Owner נשמר.")
            f.controlPackagesRemaining == null -> Verdict.Refused("לא ניתן לאמת את רשימת החבילות המוגנות, ולכן Device Owner נשמר.")
            f.controlPackagesRemaining.isNotEmpty() -> Verdict.Refused("עדיין יש חבילות המוגנות משליטת המשתמש, ולכן Device Owner נשמר.")
            f.suspendedRemaining == null -> Verdict.Refused("לא ניתן לאמת שכל האפליקציות שמגן השעתה שוחררו, ולכן Device Owner נשמר.")
            f.suspendedRemaining.isNotEmpty() ->
                Verdict.Refused("אפליקציות עדיין מושעות (${f.suspendedRemaining.joinToString()}), ולכן Device Owner נשמר.")
            else -> Verdict.Allowed
        }
    }
}

/** Result of one release attempt. [deviceOwnerKept] is true whenever the final step did not run to completion. */
sealed class ReleaseOutcome {
    object Completed : ReleaseOutcome()
    class Refused(val reason: String, val finalStepRan: Boolean = false) : ReleaseOutcome() {
        val deviceOwnerKept: Boolean get() = !finalStepRan
    }
}

/**
 * The single flow every way of leaving Device Owner uses (release, uninstall preparation, transfer to the Keeper,
 * removal through root): clear, read back, and only then take the path-specific final step. A failure anywhere
 * before the final step means the final step is never called, so Device Owner is never given up half-cleared.
 */
object ReleaseFlow {
    /**
     * @param clear removes every restriction; false means it failed part-way
     * @param clearFailure the readable reason when [clear] failed
     * @param readFacts reads Android again; throwing counts as an unreadable state
     * @param finalStep the only step that gives up ownership; returns null on success, else the reason it failed
     */
    fun attempt(
        clear: () -> Boolean,
        clearFailure: () -> String?,
        readFacts: () -> ReleaseFacts,
        finalStep: () -> String?,
    ): ReleaseOutcome {
        val cleared = try {
            clear()
        } catch (e: Throwable) {
            return ReleaseOutcome.Refused("ניקוי ההגבלות נכשל: ${e.message ?: e.javaClass.simpleName}. Device Owner נשמר.")
        }
        if (!cleared) {
            return ReleaseOutcome.Refused((clearFailure() ?: "ניקוי ההגבלות נכשל") + " Device Owner נשמר.")
        }
        val facts = try {
            readFacts()
        } catch (e: Throwable) {
            return ReleaseOutcome.Refused("לא ניתן היה לאמת את מצב ההגבלות: ${e.message ?: e.javaClass.simpleName}. Device Owner נשמר.")
        }
        val verdict = ReleaseGate.mayGiveUpOwner(facts)
        if (verdict is Verdict.Refused) return ReleaseOutcome.Refused(verdict.reason)
        val failure = try {
            finalStep()
        } catch (e: Throwable) {
            "${e.javaClass.simpleName}: ${e.message ?: "no details"}"
        }
        return if (failure == null) ReleaseOutcome.Completed else ReleaseOutcome.Refused(failure, finalStepRan = true)
    }
}

/**
 * A strong protection (one that limits the person, or makes release, removal, recovery or access to Magen harder)
 * may be switched on only while a verified recovery path exists. Without it the person would have no defined way
 * to lift the protection.
 */
object ProtectionGate {
    /**
     * Restrictions that only change comfort settings and cannot hinder release, recovery or access to Magen.
     * Everything not listed here counts as strong, so a restriction added later needs the check by default.
     */
    val COSMETIC: Set<String> = setOf(
        "no_config_brightness", "no_config_screen_timeout", "no_config_locale", "no_set_wallpaper",
        "no_printing", "no_usb_file_transfer", "no_config_bluetooth", "no_config_location",
    )

    fun requiresRecoveryPath(restrictionKey: String): Boolean = restrictionKey !in COSMETIC

    /**
     * @param ownerReleasable Magen was verified able to read back its restrictions and release itself; null = could not be
     *   determined, which refuses (never assumed true)
     * @param credentialSetNeedsRecovery a code is set, so a lost code must have a recovery code or partner path
     * @param hasRecoveryCode a recovery code exists
     * @param hasPartnerPath an accountability partner can approve a release
     * @param selfExcluded Magen itself is excluded from every restriction (always true while [SelfGuard] is active)
     */
    fun mayEnableStrongProtection(
        ownerReleasable: Boolean?,
        credentialSetNeedsRecovery: Boolean,
        hasRecoveryCode: Boolean,
        hasPartnerPath: Boolean,
        selfExcluded: Boolean = true,
    ): Verdict = when {
        !selfExcluded -> Verdict.Refused("מגן אינה מוחרגת מההגבלות של עצמה.")
        ownerReleasable == null -> Verdict.Refused("לא ניתן לאמת שמסלול השחרור עובד, ולכן הגנה חזקה לא הופעלה.")
        !ownerReleasable -> Verdict.Refused("אין מסלול שחרור שנבדק ועובד, ולכן הגנה חזקה לא הופעלה.")
        credentialSetNeedsRecovery && !hasRecoveryCode && !hasPartnerPath ->
            Verdict.Refused("מוגדר קוד אך אין קוד שחזור או שותף, ולכן קוד שנשכח לא היה ניתן לשחזור.")
        else -> Verdict.Allowed
    }

    /** One restriction: weak ones pass, strong ones pass only when [overall] allowed. */
    fun mayApply(restrictionKey: String, overall: Verdict): Verdict =
        if (requiresRecoveryPath(restrictionKey)) overall else Verdict.Allowed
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
