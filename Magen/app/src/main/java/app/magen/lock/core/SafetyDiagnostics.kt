package app.magen.lock.core

enum class DiagLevel { OK, WARN, BAD, UNKNOWN }

/** One line of the safety screen. [level] decides the colour and the icon; success is shown only for [DiagLevel.OK]. */
class DiagItem(val level: DiagLevel, val title: String, val detail: String)

/**
 * Everything the safety screen shows, taken from real readings only. A field that could not be read is null and is
 * shown as unknown, never as success.
 *
 * @param isOwner Magen is the Device Owner now
 * @param report the last comparison of the desired restrictions with Android's report; null before the first apply
 * @param applyError the last enforcement error, null when the last apply succeeded
 * @param withheld restrictions the person wanted that were deliberately not applied because no recovery path exists
 * @param ownerReleasable verified ability to read back and release; null = could not be determined
 * @param recovery verdict of [ProtectionGate]; null before the first apply
 * @param hasPin a code is set
 * @param hasRecoveryCode a recovery code exists
 * @param hasPartner an accountability partner exists
 * @param apiLevel the Android API level, used to explain the Android 6 limitation
 * @param apps what enforcement really achieved for each app the policy wants blocked (see [AppEnforcer])
 * @param appError a problem in app enforcement that is not tied to one app
 * @param suspendUnavailable why Device Owner suspension is not in use, or null while it is available
 * @param unmanagedSuspended apps Android reports as suspended that Magen does not manage
 * @param reportAgeMs how long ago [report] was taken, or null when never. Old data is shown as unknown.
 * @param appsAgeMs how long ago [apps] was taken, or null when never. Old data is shown as unknown.
 */
class SafetySnapshot(
    val isOwner: Boolean,
    val isAdmin: Boolean,
    val report: EnforcementReport?,
    val applyError: String?,
    val withheld: List<String>,
    val ownerReleasable: Boolean?,
    val recovery: Verdict?,
    val hasPin: Boolean,
    val hasRecoveryCode: Boolean,
    val hasPartner: Boolean,
    val apiLevel: Int,
    val apps: List<AppBlockStatus> = emptyList(),
    val appError: String? = null,
    val suspendUnavailable: String? = null,
    val unmanagedSuspended: List<String> = emptyList(),
    val reportAgeMs: Long? = null,
    val appsAgeMs: Long? = null,
)

/** A reading older than this is not shown as current. */
const val DIAG_STALE_MS = 5 * 60_000L

object SafetyDiagnostics {
    fun build(s: SafetySnapshot): List<DiagItem> {
        val items = ArrayList<DiagItem>()

        // 1. Device Owner
        items += if (s.isOwner) {
            DiagItem(DiagLevel.OK, "Device Owner", "מגן היא Device Owner, ולכן ההגבלות המערכתיות יכולות לפעול.")
        } else {
            DiagItem(
                DiagLevel.WARN, "Device Owner",
                if (s.isAdmin) "מגן היא מנהל מכשיר רגיל בלבד. אין אכיפה מערכתית של הגבלות, והחסימות פועלות דרך שירות הנגישות."
                else "מגן אינה מנהל מכשיר ואינה Device Owner. אין אכיפה מערכתית.",
            )
        }

        // 2. Desired versus actual
        items += enforcement(s).let { e ->
            val age = s.reportAgeMs
            when {
                e.level != DiagLevel.OK -> e
                age == null || age > DIAG_STALE_MS -> DiagItem(DiagLevel.UNKNOWN, e.title, "הנתונים ישנים או לא עודכנו לאחרונה, ולכן אינם נחשבים עדכניים. לחץ \"בדוק עכשיו\".")
                else -> e
            }
        }

        items += appItems(s)

        // 3. Withheld
        if (s.withheld.isNotEmpty()) {
            items += DiagItem(
                DiagLevel.WARN, "הגבלות שלא הופעלו בכוונה",
                "הוחזקו כי אין מסלול שחרור מאומת: ${s.withheld.sorted().joinToString()}. הן יופעלו כשייווצר מסלול שחרור.",
            )
        }

        // 4. Recovery path
        items += when (val r = s.recovery) {
            null -> DiagItem(DiagLevel.UNKNOWN, "מסלול שחרור והתאוששות", "עדיין לא נבדק. לחצו על \"בדוק עכשיו\".")
            is Verdict.Allowed -> DiagItem(DiagLevel.OK, "מסלול שחרור והתאוששות", recoveryDetail(s))
            is Verdict.Refused -> DiagItem(DiagLevel.BAD, "מסלול שחרור והתאוששות", r.reason + " " + recoveryDetail(s))
        }

        // 5. Safe release
        items += release(s)

        return items
    }

    private fun enforcement(s: SafetySnapshot): DiagItem {
        val title = "מצב רצוי מול מצב בפועל"
        if (!s.isOwner) return DiagItem(DiagLevel.UNKNOWN, title, "ללא Device Owner אין מה לאכוף מערכתית, ולכן אין מה להשוות.")
        val err = s.applyError
        if (err != null) return DiagItem(DiagLevel.BAD, title, "האכיפה נכשלה: $err")
        val r = s.report ?: return DiagItem(DiagLevel.UNKNOWN, title, "עדיין לא בוצעה בדיקה. לחצו על \"בדוק עכשיו\".")
        if (r.unknown) return DiagItem(DiagLevel.UNKNOWN, title, "לא ניתן היה לקרוא את מצב ההגבלות מאנדרואיד, ולכן אין לדעת אם האכיפה פעילה.")
        val wanted = r.desired.count { it.value }
        val active = r.actual?.count { it in r.desired.keys && r.desired[it] == true } ?: 0
        val parts = ArrayList<String>()
        if (r.missing.isNotEmpty()) parts += "לא הופעלו: ${r.missing.joinToString()}"
        if (r.leftover.isNotEmpty()) parts += "נשארו למרות שאינן רצויות: ${r.leftover.joinToString()}"
        return if (parts.isNotEmpty()) {
            DiagItem(DiagLevel.BAD, title, "האכיפה חלקית (רצויות $wanted, פעילות כצפוי $active). " + parts.joinToString(". ") + ".")
        } else {
            DiagItem(DiagLevel.OK, title, "כל $wanted ההגבלות הרצויות פעילות, ואין הגבלה פעילה שאינה רצויה.")
        }
    }

    private fun recoveryDetail(s: SafetySnapshot): String {
        val code = if (s.hasPin) "קוד מוגדר" else "אין קוד"
        val rec = if (s.hasRecoveryCode) "יש קוד שחזור" else "אין קוד שחזור"
        val partner = if (s.hasPartner) "יש שותף" else "אין שותף"
        return "($code, $rec, $partner.)"
    }

    private fun sourceName(b: BlockSource) = when (b) {
        BlockSource.SHABBAT -> "שבת/חג"
        BlockSource.PERMANENT -> "נעילה קבועה"
        BlockSource.SCHEDULE -> "לוח זמנים"
        BlockSource.PERSONAL_QUOTA -> "מכסה אישית"
        BlockSource.GROUP_QUOTA -> "מכסת קבוצה"
        BlockSource.CUSTOM_RULE -> "כלל מותאם"
    }

    private fun mechanismName(m: Mechanism) = when (m) {
        Mechanism.DEVICE_OWNER_SUSPEND -> "השעיה דרך Device Owner"
        Mechanism.ACCESSIBILITY -> "שירות נגישות"
        Mechanism.NONE -> "אין מנגנון"
    }

    /** One line per blocked app, plus a line for any general error or for suspension being unavailable. */
    private fun appItems(s: SafetySnapshot): List<DiagItem> {
        val out = ArrayList<DiagItem>()
        val blocked = s.apps.filter { it.blockedByPolicy }
        if (s.appError != null) out += DiagItem(DiagLevel.BAD, "אכיפת אפליקציות", s.appError)
        if (blocked.isNotEmpty() && s.suspendUnavailable != null) {
            out += DiagItem(DiagLevel.WARN, "השעיית אפליקציות לא זמינה", "${s.suspendUnavailable}. החסימה נשענת על שירות הנגישות בלבד.")
        }
        if (s.unmanagedSuspended.isNotEmpty()) {
            out += DiagItem(
                DiagLevel.WARN, "אפליקציות מושעות שמגן אינה מנהלת",
                "אנדרואיד מדווח שהן מושעות אך הן אינן ברשימה של מגן: ${s.unmanagedSuspended.joinToString()}. מגן לא תשחרר אותן אוטומטית.",
            )
        }
        val appsStale = s.appsAgeMs == null || s.appsAgeMs > DIAG_STALE_MS
        for (a in blocked) {
            val level = if (appsStale && a.verification == Verification.VERIFIED) DiagLevel.UNKNOWN else when (a.verification) {
                Verification.VERIFIED -> DiagLevel.OK
                Verification.UNVERIFIED -> DiagLevel.UNKNOWN
                Verification.FAILED -> DiagLevel.BAD
            }
            val state = when (a.verification) {
                Verification.VERIFIED -> "אומת"
                Verification.UNVERIFIED -> "לא אומת"
                Verification.FAILED -> "נכשל"
            }
            out += DiagItem(
                level, "חסימת אפליקציה: ${a.pkg}",
                "חסומה לפי מדיניות (${a.sources.joinToString { sourceName(it) }}). מנגנון: ${mechanismName(a.mechanism)}. מצב: $state." +
                    (a.note?.let { " $it" } ?: "") + if (appsStale) " הנתונים ישנים או לא עודכנו, ולכן אינם נחשבים עדכניים." else "",
            )
        }
        return out
    }

    private fun release(s: SafetySnapshot): DiagItem {
        val title = "האם ניתן לשחרר בבטחה"
        val note = if (s.apiLevel < 24) {
            " באנדרואיד 6 הבדיקה מתבססת על ההגבלות המשולבות של כל המנהלים; אם הגבלה נשארת, השחרור יסורב."
        } else ""
        return when {
            !s.isOwner -> DiagItem(DiagLevel.UNKNOWN, title, "מגן אינה Device Owner, ולכן אין בעלות לשחרר.")
            s.ownerReleasable == null ->
                DiagItem(DiagLevel.UNKNOWN, title, "לא ניתן היה לבדוק שמגן מסוגלת לקרוא בחזרה את ההגבלות שלה, ולכן אין לדעת אם שחרור בטוח אפשרי.$note")
            s.ownerReleasable == false ->
                DiagItem(DiagLevel.BAD, title, "השחרור אינו בטוח: אנדרואיד לא אפשר קריאה של מצב ההגבלות.$note")
            s.recovery !is Verdict.Allowed ->
                DiagItem(DiagLevel.WARN, title, "מגן מסוגלת לקרוא את מצב ההגבלות, אך מסלול ההתאוששות חסר.$note")
            else ->
                DiagItem(DiagLevel.OK, title, "מגן מסוגלת לקרוא בחזרה את ההגבלות ולשחרר בהדרגה. זו בדיקת יכולת, לא שחרור בפועל; השחרור עצמו נבדק מחדש בעת הביצוע.$note")
        }
    }

    /** The overall line is OK only when every item is OK. Unknown, partial or failed never yields success. */
    fun allOk(items: List<DiagItem>): Boolean = items.isNotEmpty() && items.all { it.level == DiagLevel.OK }
}
