package app.magen.lock.core

/** Which mechanism is (or would be) stopping an app. */
enum class Mechanism { DEVICE_OWNER_SUSPEND, ACCESSIBILITY, NONE }

/** How far the result is proven. A successful API call alone is never [VERIFIED]. */
enum class Verification {
    /** Android was asked again afterwards and reports the app as suspended. */
    VERIFIED,
    /** The mechanism is expected to act but nothing proves it (accessibility only, or the readback was not possible). */
    UNVERIFIED,
    /** The attempt failed, or Android reports the opposite of what was wanted. */
    FAILED,
}

/**
 * What Magen can say about one app: whether policy wants it blocked, why, which mechanism stands behind it, whether
 * that was verified, and any error or compatibility limit.
 */
class AppBlockStatus(
    val pkg: String,
    val sources: List<BlockSource>,
    val mechanism: Mechanism,
    val verification: Verification,
    val note: String? = null,
) {
    val blockedByPolicy: Boolean get() = sources.isNotEmpty()
}

/** The Android calls the enforcer needs, so the logic can be tested without a device. */
interface SuspendApi {
    /** Suspends or resumes [pkgs]; returns the ones Android refused. Throws when the call itself failed. */
    fun setSuspended(pkgs: List<String>, suspended: Boolean): List<String>

    /** What Android reports now, or null when it cannot be read. */
    fun isSuspended(pkg: String): Boolean?

    /** False only when the package is really gone; a failed lookup must answer true (never drop on doubt). */
    fun isInstalled(pkg: String): Boolean
}

/**
 * Whether suspension may be used right now. [available] false carries the reason. It is computed from real state
 * (Device Owner, Android version, the safety gate) by the caller; here it is only consumed.
 */
class SuspendCapability(val available: Boolean, val reason: String? = null) {
    companion object {
        fun ok() = SuspendCapability(true)
        fun unavailable(reason: String) = SuspendCapability(false, reason)
    }
}

class SyncResult(
    val statuses: List<AppBlockStatus>,
    /** Packages Magen suspended and could not resume. They stay in the managed list and are retried. */
    val resumeFailed: Set<String>,
    /** A problem that is not tied to one package (the call threw, the list could not be saved). */
    val error: String?,
    /** Apps Magen currently holds suspended. */
    val managed: Set<String>,
    /**
     * Apps Android reports as suspended that are not on Magen's list. Android does not say who suspended them, so
     * Magen never resumes them; it reports them so a list that no longer matches reality is visible.
     */
    val unmanagedSuspended: Set<String> = emptySet(),
)

/**
 * Applies the policy decisions with Device Owner suspension and reports what really happened.
 *
 * Safety rules, each covered by a test:
 * - Magen, its Keeper and every "essential" package are never passed to the API, whatever the input says.
 * - Only packages Magen itself suspended (the managed list) are ever resumed; nobody else's suspension is touched.
 * - The managed list is saved BEFORE the call, so a crash in the middle cannot leave an app suspended that Magen
 *   would never resume.
 * - When suspension is not available (not Device Owner, old Android, the safety gate refuses), everything Magen
 *   suspended is resumed (rollback), and nothing is suspended.
 * - A failure to resume (refused, or still suspended / unreadable afterwards) never removes the package from the managed list.
 * - A managed app that was uninstalled is dropped from the list (its suspension is gone with it).
 * - Success is reported only after Android reads the package back as suspended.
 */
class AppEnforcer(
    private val api: SuspendApi,
    initialManaged: Set<String>,
    private val persist: (Set<String>) -> Boolean,
) {
    private var managed: Set<String> = SelfGuard.withoutProtected(initialManaged)

    val managedPackages: Set<String> get() = managed

    @Synchronized
    fun sync(
        desired: Map<String, List<BlockSource>>,
        essential: (String) -> Boolean,
        capability: SuspendCapability,
        accessibilityRunning: Boolean,
        /** Every app that has a rule of its own, wanted or not, so a leftover suspension of one of them is noticed. */
        known: Collection<String> = emptyList(),
    ): SyncResult {
        var error: String? = null
        val statuses = ArrayList<AppBlockStatus>()
        val wanted = LinkedHashMap<String, List<BlockSource>>()
        for ((pkg, src) in desired) {
            if (src.isEmpty()) continue
            if (SelfGuard.isProtectedLoose(pkg) || essential(pkg)) {
                statuses += AppBlockStatus(pkg, emptyList(), Mechanism.NONE, Verification.UNVERIFIED, "אפליקציה חיונית או מוגנת: לא נחסמת לעולם")
            } else wanted[pkg] = src
        }

        // An app that was uninstalled takes its suspension with it. Keeping it listed would make every resume fail,
        // retry forever and block the release of Device Owner, so it is dropped (only when it is really gone).
        val gone = managed.filter { !api.isInstalledSafe(it) }.toSet()
        if (gone.isNotEmpty()) {
            managed = managed - gone
            if (!persist(managed)) error = error ?: "לא ניתן היה לשמור את רשימת האפליקציות המושעות"
        }

        // ---- resume: everything Magen holds that is no longer wanted, or everything when suspension is off ----
        val toResume = if (capability.available) managed - wanted.keys else managed
        val resumeFailed = LinkedHashSet<String>()
        if (toResume.isNotEmpty()) {
            val failed = try {
                api.setSuspended(toResume.toList(), false).toSet()
            } catch (t: Throwable) {
                error = "שחרור השעיה נכשל: ${t.javaClass.simpleName}"
                toResume
            }
            // A call that returned without a refusal is not proof: read each app back before letting it go.
            val stillSuspended = (toResume - failed).filter { api.isSuspendedSafe(it) != false }.toSet()
            resumeFailed += failed + stillSuspended
            managed = managed - (toResume - failed - stillSuspended)
            if (!persist(managed)) error = error ?: "לא ניתן היה לשמור את רשימת האפליקציות המושעות"
        }

        // ---- suspend ----
        val suspendFailed = HashMap<String, String>()
        val verified = HashSet<String>()
        val unreadable = HashSet<String>()
        if (capability.available && wanted.isNotEmpty()) {
            val need = ArrayList<String>()
            for (pkg in wanted.keys) {
                when (api.isSuspendedSafe(pkg)) {
                    true -> if (pkg in managed) verified += pkg else suspendFailed[pkg] = "האפליקציה כבר מושעית על ידי גורם אחר; מגן לא תשחרר אותה"
                    else -> need += pkg
                }
            }
            if (need.isNotEmpty()) {
                // Write-ahead: remember first, call after, so a crash cannot strand a suspended app.
                managed = managed + need
                if (!persist(managed)) {
                    managed = managed - need.toSet()
                    error = error ?: "לא ניתן היה לשמור את רשימת האפליקציות המושעות, ולכן לא בוצעה השעיה"
                    need.forEach { suspendFailed[it] = "השעיה לא בוצעה: אין אפשרות לשמור מצב לשחזור" }
                } else {
                    val failed = try {
                        api.setSuspended(need, true).toSet()
                    } catch (t: Throwable) {
                        error = error ?: "קריאת ההשעיה נכשלה: ${t.javaClass.simpleName}"
                        need.toSet()
                    }
                    for (pkg in need) {
                        when {
                            pkg in failed -> suspendFailed[pkg] = "אנדרואיד סירב להשעות את האפליקציה"
                            else -> when (api.isSuspendedSafe(pkg)) {
                                true -> verified += pkg
                                false -> suspendFailed[pkg] = "אנדרואיד דיווח הצלחה אך האפליקציה אינה מושעית"
                                null -> unreadable += pkg
                            }
                        }
                    }
                    // Packages that were not suspended are not Magen's to resume.
                    val notSuspended = need.filter { it in suspendFailed }.toSet()
                    if (notSuspended.isNotEmpty()) {
                        managed = managed - notSuspended
                        if (!persist(managed)) error = error ?: "לא ניתן היה לשמור את רשימת האפליקציות המושעות"
                    }
                }
            }
        }

        // ---- report ----
        for ((pkg, src) in wanted) {
            statuses += when {
                pkg in verified -> AppBlockStatus(pkg, src, Mechanism.DEVICE_OWNER_SUSPEND, Verification.VERIFIED)
                pkg in unreadable -> AppBlockStatus(pkg, src, Mechanism.DEVICE_OWNER_SUSPEND, Verification.UNVERIFIED, "ההשעיה בוצעה אך לא ניתן היה לקרוא אותה בחזרה")
                else -> {
                    val why = suspendFailed[pkg] ?: capability.reason ?: "השעיה אינה זמינה"
                    if (accessibilityRunning) {
                        val failed = pkg in suspendFailed
                        AppBlockStatus(
                            pkg, src, Mechanism.ACCESSIBILITY, if (failed) Verification.FAILED else Verification.UNVERIFIED,
                            "נאכף רק בעת פתיחת האפליקציה דרך שירות הנגישות, ללא הוכחה שהחסימה הצליחה. $why",
                        )
                    } else {
                        AppBlockStatus(pkg, src, Mechanism.NONE, Verification.FAILED, "אין מנגנון אכיפה זמין. $why")
                    }
                }
            }
        }
        val unmanaged = LinkedHashSet<String>()
        for (pkg in (known + wanted.keys).toSet()) {
            if (SelfGuard.isProtectedLoose(pkg) || essential(pkg) || pkg in managed) continue
            if (api.isSuspendedSafe(pkg) == true) unmanaged += pkg
        }
        return SyncResult(statuses, resumeFailed, error, managed, unmanaged)
    }

    private fun SuspendApi.isInstalledSafe(pkg: String): Boolean = try { isInstalled(pkg) } catch (t: Throwable) { true }

    private fun SuspendApi.isSuspendedSafe(pkg: String): Boolean? = try { isSuspended(pkg) } catch (t: Throwable) { null }
}

/** Which apps the policy wants blocked right now, from the one central decision. Never calls Android. */
object AppPolicyEngine {
    /**
     * Decides every candidate through [RuleRunner.decideFor] (the same [BlockEngine] schedule, quota, group, Shabbat
     * and rule logic that the foreground check uses) and returns only those that are blocked, with their reasons.
     */
    fun blocked(
        runner: RuleRunner,
        candidates: Collection<String>,
        wallMs: Long,
        elapsed: Long,
        boot: Int,
        offsetMs: Long,
        essential: (String) -> Boolean,
    ): Map<String, List<BlockSource>> {
        val out = LinkedHashMap<String, List<BlockSource>>()
        for (pkg in candidates) {
            if (SelfGuard.isProtectedLoose(pkg) || essential(pkg)) continue
            val d = runner.decideFor(wallMs, elapsed, boot, offsetMs, pkg, false)
            if (d.blocked) out[pkg] = d.sources
        }
        return out
    }
}
