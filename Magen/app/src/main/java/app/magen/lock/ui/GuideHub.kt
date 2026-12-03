package app.magen.lock.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.magen.lock.R

// ---- content model -------------------------------------------------------------------------------------

private class T(val he: String, val en: String)

private sealed interface Block
private class H(val t: T) : Block
private class P(val t: T) : Block
private class Bullets(val items: List<T>) : Block
private class Numbered(val items: List<T>) : Block
private class Warn(val t: T) : Block
private class StrongStep(val title: Int, val body: Int, val cmd: String?) : Block
private object Compare : Block

private class Guide(val id: String, val title: T, val summary: T, val blocks: List<Block>)

private fun t(he: String, en: String) = T(he, en)

private val GUIDES: List<Guide> = listOf(
    Guide(
        "map",
        t("איפה כל דבר נמצא", "Where everything is"),
        t("סיור קצר בלשוניות ובכלים של מגן.", "A short tour of the tabs and tools."),
        listOf(
            P(t("מגן מחולקת לשש לשוניות. הנה מה שתמצאו בכל אחת:", "Magen has six tabs. Here is what each one holds:")),
            Bullets(
                listOf(
                    t("בית: מצב ההגנה, מתג החסימות הראשי והשהיה לשעה.", "Home: the protection status, the main blocking switch and a one-hour pause."),
                    t("חסימות: אילו אפליקציות נעולות, אילו חלקים בהגדרות סגורים, וחסימה לפי טקסט.", "Blockings: which apps are locked, which parts of Settings are closed, and blocking by text."),
                    t("זמנים: מכסות יומיות, לוחות זמנים ומכסות משותפות לקבוצת אפליקציות.", "Times: daily quotas, schedules and shared quotas for groups of apps."),
                    t("הגנה: חסימת התקנות, הגנה מפני הסרה והגנה משינוי שעה.", "Protection: install blocking, uninstall protection and time-change protection."),
                    t("התראות: יומן של כל מה שקרה, ומה דורש טיפול.", "Notifications: a log of everything that happened, and what needs attention."),
                    t("הגדרות: קוד כניסה, מראה ושפה, גיבוי, שחרור והסרה.", "Settings: your code, appearance and language, backup, release and removal."),
                ),
            ),
            H(t("כלים מתקדמים", "Advanced tools")),
            P(t("בלשונית הבית, תחת „כלים מתקדמים”, נמצאים מיקוד, מצב מחויבות, חסימת אתרים, תנאים לפי מקום, מפתח NFC ושותף אחריות.", "On the Home tab, under “Advanced tools”, you will find focus sessions, commitment mode, website blocking, place rules, an NFC key and an accountability partner.")),
        ),
    ),
    Guide(
        "levels",
        t("מצב רגיל או מצב חזק?", "Regular or strong mode?"),
        t("מה ההבדל, ואיזה מהם מתאים לכם.", "What the difference is, and which one suits you."),
        listOf(
            H(t("מצב רגיל", "Regular mode")),
            P(t("הכי פשוט: מפעילים שירות נגישות ומגן עובדת. לא צריך מחשב. מגן רואה איזו אפליקציה פתוחה וסוגרת אותה כשצריך.", "The simplest option: turn on the accessibility service and Magen works. No computer needed. Magen sees which app is open and closes it when it must.")),
            P(t("המגבלה: שירות נגישות הוא שירות רגיל, ומי שיודע אפשר לכבות אותו. בנוסף מגן מקשה על כיבוי והסרה, אבל לא יכולה למנוע אותם לגמרי.", "The limit: an accessibility service is a normal service, and someone who knows how can turn it off. Magen makes turning it off or removing it harder, but cannot prevent it completely.")),
            H(t("מצב חזק (Device Owner)", "Strong mode (Device Owner)")),
            P(t("בהגדרה חד־פעמית ממחשב (כחמש דקות) אנדרואיד עצמו הופך את מגן למנהלת המכשיר. אז חלק מהחסימות נאכפות על ידי המערכת, ולא תלויות בשירות הנגישות: חסימת התקנה מקבצים, הגנה משינוי שעה ועוד.", "With a one-time setup from a computer (about five minutes), Android itself makes Magen the device manager. Then some blocks are enforced by the system and no longer depend on the accessibility service: installing from files, time-change protection and more.")),
            Compare,
            H(t("מה לבחור?", "Which one to choose?")),
            Bullets(
                listOf(
                    t("לשימוש עצמי או במשפחה שבה יש אמון: רגיל מספיק.", "For personal use, or a family with trust: regular is enough."),
                    t("כשצריך הגנה שקשה לעקוף, למשל מכשיר לילד: מצב חזק.", "When you need protection that is hard to get around, for example a child's device: strong mode."),
                ),
            ),
            P(t("בהמשך אפשר לעבור ממצב אחד לשני. ההגדרה של מצב חזק נמצאת במדריך „הפעלת מצב חזק”.", "You can switch later. Setting up strong mode is covered in the guide “Setting up strong mode”.")),
        ),
    ),
    Guide(
        "status",
        t("איך לקרוא את מצב ההגנה", "How to read the protection status"),
        t("מה ההבדל בין „הופעל”, „פועל” ו„מאומת”.", "The difference between “enabled”, “running” and “verified”."),
        listOf(
            P(t("בבית ובהגנה מופיעות שורות סטטוס. לכל שורה צבע:", "The Home and Protection tabs show status lines. Each has a colour:")),
            Bullets(
                listOf(
                    t("ירוק: הכול תקין.", "Green: all is well."),
                    t("כתום: משהו חסר או לא פעיל. לרוב יש כפתור תיקון לידו.", "Orange: something is missing or off. There is usually a fix button next to it."),
                    t("אפור: לא רלוונטי במצב שבחרתם.", "Grey: not relevant for the mode you chose."),
                ),
            ),
            H(t("שלוש דרגות של „תקין”", "Three levels of “fine”")),
            Bullets(
                listOf(
                    t("הרשאה ניתנה: אנדרואיד אומר שאישרתם אותה. זה לבד לא מוכיח שמשהו עובד.", "Permission granted: Android says you approved it. This alone does not prove anything works."),
                    t("שירות פועל: מגן רואה שהשירות באמת רץ עכשיו. אנדרואיד יכול לעצור שירות בלי להודיע.", "Service running: Magen sees that the service is really running now. Android can stop a service without telling you."),
                    t("מאומת: מגן שאלה את אנדרואיד ישירות וקיבלה אישור, כמו בבדיקת Device Owner.", "Verified: Magen asked Android directly and got confirmation, as with the Device Owner check."),
                ),
            ),
            P(t("אם שורה כתומה לא נעלמת אחרי התיקון, פתחו את לשונית ההתראות: שם מופיע האירוע עם הסבר.", "If an orange line does not go away after the fix, open the Notifications tab: the event is listed there with an explanation.")),
        ),
    ),
    Guide(
        "strong",
        t("הפעלת מצב חזק", "Setting up strong mode"),
        t("צעד אחר צעד, ממחשב, בכחמש דקות.", "Step by step, from a computer, in about five minutes."),
        listOf(
            P(t("במצב חזק מגן הופכת למנהלת המכשיר (Device Owner), ואנדרואיד עצמו אוכף את החוקים. ההגדרה נעשית פעם אחת, ואי אפשר לעשות אותה מהטלפון בלבד.", "In strong mode Magen becomes the device manager (Device Owner) and Android itself enforces the rules. You set it up once, and it cannot be done from the phone alone.")),
            Warn(t("לפני שמתחילים: שמרו את קוד השחזור במקום בטוח. הגדרת Device Owner משנה את הרשאות הניהול של המכשיר.", "Before you start: keep your recovery code somewhere safe. Setting up Device Owner changes the management permissions of the device.")),
            StrongStep(R.string.g1_t, R.string.g1_b, null),
            StrongStep(R.string.g2_t, R.string.g2_b, null),
            StrongStep(R.string.g3_t, R.string.g3_b, null),
            StrongStep(R.string.g4_t, R.string.g4_b, "adb devices"),
            StrongStep(R.string.g5_t, R.string.g5_b, ADB_CMD),
            StrongStep(R.string.g6_t, R.string.g6_b, null),
            H(t("אם משהו נכשל", "If something fails")),
            Bullets(
                listOf(
                    t("ההגדרה נכשלה: ודאו שכל החשבונות והמשתמשים הנוספים הוסרו זמנית, ונסו שוב.", "Setup failed: make sure all accounts and extra users were removed temporarily, and try again."),
                    t("המחשב לא רואה את הטלפון: נסו כבל אחר, אשרו את הבקשה בטלפון והריצו שוב adb devices.", "The computer does not see the phone: try another cable, approve the request on the phone and run adb devices again."),
                    t("מופיע unauthorized: בטלו את אישורי ניפוי הבאגים בהגדרות למפתחים, חברו שוב ואשרו.", "You see unauthorized: revoke the USB debugging authorizations in developer options, reconnect and approve."),
                ),
            ),
        ),
    ),
    Guide(
        "blocking",
        t("חסימת אפליקציות והגדרות", "Blocking apps and settings"),
        t("נעילת אפליקציות, סגירת דפי הגדרות וחסימה לפי טקסט.", "Locking apps, closing Settings pages and blocking by text."),
        listOf(
            H(t("נעילת אפליקציה", "Locking an app")),
            P(t("בלשונית חסימות, „חסימת אפליקציות”, בוחרים אפליקציה ואת אופן הנעילה: בקוד, או „עד שנפתחת מתוך מגן”. אפליקציות מערכת חיוניות (חיוג, מסך הבית, ההגדרות) אף פעם לא ננעלות.", "In the Blockings tab, “Block apps”, pick an app and how it locks: with your code, or “until opened from Magen”. Essential system apps (dialer, home screen, Settings) are never locked.")),
            H(t("חסימת חלקי הגדרות", "Blocking parts of Settings")),
            P(t("אפשר לסגור דפים מסוימים בהגדרות של אנדרואיד (Wi‑Fi, VPN, התקנות ועוד). כל קטגוריה היא מתג, ובתוכה תתי־הגדרות. לא כל דף קיים בכל מכשיר, כי יצרנים שונים קוראים לדפים בשמות שונים.", "You can close certain Android Settings pages (Wi‑Fi, VPN, installs and more). Each category is a switch with sub-settings inside. Not every page exists on every device, because manufacturers name pages differently.")),
            H(t("דף שלא נמצא ברשימה", "A page that is not in the list")),
            Numbered(
                listOf(
                    t("פתחו „חסימות נוספות”.", "Open “More blocking”."),
                    t("הקלידו מילה שמופיעה בכותרת הדף, או השתמשו ב„בחירה מהמסך”.", "Type a word from the page title, or use “Pick from screen”."),
                    t("הכלל צריך להיות ממוקד: מילה כללית כמו „הגדרות” תיסגר בכל מסך ולכן נדחית.", "Keep the rule specific: a generic word like “Settings” would close every screen, so it is refused."),
                ),
            ),
        ),
    ),
    Guide(
        "quotas",
        t("מכסות זמן", "Time quotas"),
        t("הגבלת מספר הדקות ליום לאפליקציה או לקבוצה.", "Limit the minutes per day for an app or a group."),
        listOf(
            H(t("מה זו מכסה?", "What is a quota?")),
            P(t("מכסה היא מספר הדקות המותר ביום לאפליקציה. כשהן נגמרות האפליקציה נחסמת עד תחילת היום הבא. המונה מתאפס בחצות לפי השעה במכשיר.", "A quota is the number of minutes an app may be used per day. When they run out, the app is blocked until the next day. The counter resets at midnight, device time.")),
            Bullets(
                listOf(
                    t("נספר רק הזמן שבו האפליקציה בחזית, על המסך.", "Only time with the app in the foreground, on screen, is counted."),
                    t("0 דקות פירושו שהאפליקציה חסומה באותו יום.", "0 minutes means the app is blocked that day."),
                    t("לפני הסוף מגן שולחת התראה שנותרו מעט דקות.", "Shortly before the end, Magen sends a notification that a few minutes are left."),
                ),
            ),
            H(t("מכסה לאפליקציה אחת", "A quota for one app")),
            Numbered(
                listOf(
                    t("זמנים ← „מכסות שימוש”.", "Times → “Usage quotas”."),
                    t("בחרו אפליקציה.", "Pick an app."),
                    t("הפעילו „מכסת זמן יומית” והזינו דקות. אפשר גם מכסה שונה לכל יום בשבוע.", "Turn on “Daily time quota” and enter minutes. You can also set a different quota for each weekday."),
                    t("שמרו.", "Save."),
                ),
            ),
            H(t("מכסה משותפת", "A shared quota")),
            P(t("כמה אפליקציות יכולות לחלוק מכסה אחת, למשל „משחקים: 45 דקות ביחד”. זמנים ← „קבוצות” ← מכסה משותפת חדשה, נותנים שם ובוחרים את האפליקציות.", "Several apps can share one quota, for example “Games: 45 minutes together”. Times → “Groups” → new shared quota, give it a name and choose the apps.")),
            H(t("הפסקות", "Breaks")),
            P(t("בזמן „הפסקה מתוזמנת” המכסה מושהית ולא נספרת.", "During a “scheduled break” the quota is paused and not counted.")),
        ),
    ),
    Guide(
        "schedules",
        t("לוחות זמנים", "Schedules"),
        t("חסימה בימים ובשעות קבועים.", "Block on fixed days and hours."),
        listOf(
            P(t("לוח זמנים חוסם אפליקציה (או את כל המכשיר) בשעות שקבעתם, בכל שבוע.", "A schedule blocks an app (or the whole device) at the hours you set, every week.")),
            H(t("לאפליקציה אחת", "For one app")),
            Numbered(
                listOf(
                    t("זמנים ← „לוחות זמנים”, ובחירת אפליקציה.", "Times → “Schedules”, and pick an app."),
                    t("בחרו יום, שעת התחלה ושעת סיום ולחצו „הוסף זמן”.", "Pick a day, a start and an end time and tap “Add time”."),
                    t("שעת סיום מוקדמת משעת ההתחלה (למשל 22:00 עד 06:00) פירושה שהחסימה ממשיכה אחרי חצות.", "An end time earlier than the start (for example 22:00 to 06:00) means the block continues past midnight."),
                ),
            ),
            H(t("לכל המכשיר", "For the whole device")),
            P(t("זמנים ← „כל המכשיר”. החסימה חלה על כל האפליקציות המנוהלות, בנוסף ללוח של כל אפליקציה. אפליקציות חיוניות לא נחסמות.", "Times → “Whole device”. The block applies to all managed apps, in addition to each app's own schedule. Essential apps are not blocked.")),
            H(t("חריגים לפי תאריך", "Date exceptions")),
            P(t("לתאריך מסוים אפשר להוסיף חריג: „התר” (למשל יום חופש) או „חסום” (למשל מבחן). החריג גובר על הלוח השבועי.", "For a specific date you can add an exception: “Allow” (a day off, say) or “Block” (an exam, say). The exception overrides the weekly schedule.")),
            Warn(t("שינוי השעה במכשיר לא עוקף את הלוח: מגן מודדת זמן בשעון שאי אפשר להזיז.", "Changing the device clock does not get around the schedule: Magen measures time with a clock that cannot be moved.")),
        ),
    ),
    Guide(
        "focus",
        t("מיקוד ומצב מחויבות", "Focus and commitment mode"),
        t("זמן ריכוז בלי הסחות, ונעילה שאי אפשר לבטל.", "Distraction-free time, and a lock you cannot cancel."),
        listOf(
            H(t("סשן מיקוד", "Focus session")),
            P(t("בזמן הסשן כל אפליקציה שאינה ברשימה המותרת נחסמת. אפשר רציף, או פומודורו: 25 דקות עבודה ו־5 הפסקה (או 50 ו־10). בהפסקה החסימה מושהית.", "During the session every app that is not on the allowed list is blocked. It can be continuous, or Pomodoro: 25 minutes of work and 5 of break (or 50 and 10). Blocking pauses during breaks.")),
            Numbered(
                listOf(
                    t("בית ← כלים מתקדמים ← סשני מיקוד.", "Home → Advanced tools → Focus sessions."),
                    t("בחרו משך וסגנון.", "Choose a length and a style."),
                    t("בחרו את האפליקציות המותרות והתחילו.", "Choose the allowed apps and start."),
                ),
            ),
            H(t("מצב מחויבות", "Commitment mode")),
            P(t("נועל את ההגדרות לזמן שבחרתם, מיום עד 90 יום. אי אפשר לבטל או לקצר, רק להאריך. בזמן הנעילה אי אפשר לכבות חסימות, להשהות, או לסיים מיקוד מוקדם.", "Locks the settings for the time you choose, from one day to 90 days. It cannot be cancelled or shortened, only extended. While it is on you cannot turn blocking off, pause, or end a focus session early.")),
            Warn(t("הסרת מגן דרך הגדרות אנדרואיד היא יכולת של המערכת. הגנה עצמית ומצב חזק מקשים עליה, אך מצב מחויבות לבדו לא יכול למנוע אותה.", "Removing Magen through Android settings is a system ability. Self-protection and strong mode make it harder, but commitment mode alone cannot prevent it.")),
        ),
    ),
    Guide(
        "advanced",
        t("אתרים, מקומות, מפתח ושותף", "Websites, places, key and partner"),
        t("סינון אתרים, כללים לפי מיקום, תג NFC ושותף אחריות.", "Website filtering, location rules, an NFC tag and an accountability partner."),
        listOf(
            H(t("חסימת אתרים", "Website blocking")),
            P(t("מגן קוראת את שורת הכתובת בדפדפן וסוגרת את הדף באתר חסום. מוסיפים כתובות, או מפעילים קטגוריות. לחיפוש בטוח בכל האפליקציות, הגדירו DNS משפחתי (הדף מראה איך).", "Magen reads the browser's address bar and closes the page on a blocked site. Add addresses or turn on categories. For safe search in all apps, set a family DNS (the page shows how).")),
            H(t("תנאים לפי מקום", "Place rules")),
            P(t("מגדירים מקום (בית, עבודה, בית ספר) ולו כלל חסימה, שחל רק כשאתם שם. דורש הרשאת מיקום; כדי שיעבוד כשהאפליקציה סגורה בחרו „תמיד”. כשהמיקום לא ידוע הכלל לא חל.", "Define a place (home, work, school) with a blocking rule that applies only while you are there. It needs location permission; to work with the app closed, choose “Always”. When the location is unknown, the rule does not apply.")),
            H(t("מפתח NFC", "NFC key")),
            P(t("תג NFC (מדבקה או כרטיס) יכול להחליף את הקוד. מצמידים לגב המכשיר ומגדירים. אפשר להשאיר את התג אצל אדם אחר, ואז אי אפשר להסיר חסימות בלעדיו.", "An NFC tag (sticker or card) can replace your code. Hold it to the back of the phone and set it. You can leave the tag with another person, and then blocks cannot be removed without it.")),
            H(t("שותף אחריות", "Accountability partner")),
            Bullets(
                listOf(
                    t("התראות: הודעת SMS לשותף כשההגנה משתנה.", "Alerts: an SMS to the partner when protection changes."),
                    t("עוד זמן: מסך החסימה מציע „בקש עוד זמן מהשותף”. השותף מזין את הבקשה אצלו ומקבל קוד בן 6 ספרות, שמזינים אצלכם. הקוד תקף פעם אחת.", "More time: the blocked screen offers “Ask the partner for more time”. The partner enters the request on their phone and gets a 6-digit code, which you enter on yours. The code works once."),
                ),
            ),
        ),
    ),
    Guide(
        "release",
        t("שחרור והסרה", "Release and removal"),
        t("איך מסירים את מגן בבטחה.", "How to remove Magen safely."),
        listOf(
            P(t("מגן מוגנת מפני הסרה. כדי להסיר אותה: הגדרות ← שחרור והסרה. יש כמה דרכים, לפי המצב:", "Magen is protected against removal. To remove it: Settings → Release and removal. There are several ways, depending on your mode:")),
            Bullets(
                listOf(
                    t("אישור הסרה: מסיר את ההגנה ומחכה 10 דקות. בזמן הזה אפשר להסיר את האפליקציה רגיל. ביטול ההסרה מחזיר את ההגנה.", "Approve removal: lifts the protection for 10 minutes, during which you can uninstall normally. Cancelling restores protection."),
                    t("הסרת Device Owner: במצב חזק, מבקשת מאנדרואיד לשחרר. עובדת ברוב המכשירים.", "Remove Device Owner: in strong mode, asks Android to release. Works on most devices."),
                    t("העברה ל„מגן – שומר בעלות”: אם ההסרה הרגילה נכשלת, מעבירה את הבעלות לאפליקציה הקטנה ואפשר להחזיר.", "Transfer to “Magen – Owner keeper”: if the normal removal fails, hands ownership to the small app, and it can be returned."),
                    t("הסרה דרך Root: רק למכשירים עם Root, כמוצא אחרון.", "Remove via root: only for rooted devices, as a last resort."),
                ),
            ),
            P(t("אפשר להסיר Device Owner רק כשמגן היא הבעלים, ולכן הכפתורים האלה אפורים במצב רגיל.", "Device Owner can only be removed when Magen is the owner, so those buttons are grey in regular mode.")),
        ),
    ),
)

/** Opens the guide hub (or a single guide). The ids are those used in [GUIDES]. */
fun openGuide(id: String? = null) {
    Session.guidePage = id
    Session.showGuide = true
}

/** A small link that opens one guide from the relevant screen. */
@Composable
fun GuideLink(id: String, label: String = "איך זה עובד? מדריך") {
    TextButton(onClick = { openGuide(id) }) {
        Icon(Icons.Outlined.Info, null, Modifier.size(18.dp))
        Spacer(Modifier.size(6.dp))
        Text(label)
    }
}

// ---- screens -------------------------------------------------------------------------------------------

@Composable
fun GuideScreen(onClose: () -> Unit) {
    val en = Lang.isEnglish(LocalContext.current)
    var current by rememberSaveable { mutableStateOf(Session.guidePage) }
    // A guide opened from a screen returns to that screen; only a guide picked from the hub returns to the hub.
    val direct = rememberSaveable { Session.guidePage != null }
    LaunchedEffectConsume()
    val open = GUIDES.firstOrNull { it.id == current }
    val back: () -> Unit = { if (open != null && !direct) current = null else onClose() }
    BackHandler(onBack = back)
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(Modifier.fillMaxSize().systemBarsPadding()) {
            BackBar(onBack = back, description = if (en) "Back" else "חזרה")
            if (open == null) {
                Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp)) {
                    Text(if (en) "Guides" else "מדריכים", style = MaterialTheme.typography.headlineSmall)
                    Text(
                        if (en) "Short guides by topic. Tap one to read it." else "הסברים קצרים לפי נושא. לוחצים על נושא כדי לקרוא.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 2.dp, bottom = 8.dp),
                    )
                    GUIDES.forEachIndexed { i, g ->
                        FlatRow(
                            icon = Icons.Outlined.Info,
                            title = if (en) g.title.en else g.title.he,
                            summary = if (en) g.summary.en else g.summary.he,
                            modifier = Modifier.testTag("guide_${g.id}"),
                        ) { current = g.id }
                        if (i < GUIDES.lastIndex) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                    }
                }
            } else {
                GuidePage(open, en)
            }
        }
    }
}

/** Forget the requested page once it has been used, so reopening the hub later starts at the list. */
@Composable
private fun LaunchedEffectConsume() {
    androidx.compose.runtime.LaunchedEffect(Unit) { Session.guidePage = null }
}

@Composable
private fun GuidePage(g: Guide, en: Boolean) {
    val clipboard = LocalClipboardManager.current
    val ctx = LocalContext.current
    var step = 0
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 4.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(if (en) g.title.en else g.title.he, style = MaterialTheme.typography.headlineSmall)
        g.blocks.forEach { b ->
            when (b) {
                is H -> Text(if (en) b.t.en else b.t.he, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp))
                is P -> Text(if (en) b.t.en else b.t.he, style = MaterialTheme.typography.bodyLarge)
                is Bullets -> Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    b.items.forEach { Row { Text("•  ", color = MaterialTheme.colorScheme.primary); Text(if (en) it.en else it.he, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge) } }
                }
                is Numbered -> Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    b.items.forEachIndexed { i, it ->
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Box(Modifier.size(26.dp).background(MaterialTheme.colorScheme.primaryContainer, CircleShape), contentAlignment = Alignment.Center) {
                                Text("${i + 1}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                            Text(if (en) it.en else it.he, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                        }
                    }
                }
                is Warn -> Surface(shape = RoundedCornerShape(16.dp), color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.55f)) {
                    Text(if (en) b.t.en else b.t.he, Modifier.fillMaxWidth().padding(14.dp), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onErrorContainer)
                }
                is StrongStep -> {
                    step++
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.padding(top = 6.dp)) {
                        Box(Modifier.size(30.dp).background(MaterialTheme.colorScheme.primary, CircleShape), contentAlignment = Alignment.Center) {
                            Text("$step", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                        }
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(stringResource(b.title), fontWeight = FontWeight.Bold)
                            Text(stringResource(b.body), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            if (b.cmd != null) {
                                CommandBox(b.cmd)
                                TextButton(onClick = { clipboard.setText(AnnotatedString(b.cmd)); toastCopied(ctx) }) {
                                    Icon(Icons.Filled.ContentCopy, null, Modifier.size(18.dp))
                                    Spacer(Modifier.size(6.dp))
                                    Text(stringResource(R.string.copy_cmd))
                                }
                            }
                        }
                    }
                }
                Compare -> CompareDialogLink()
            }
        }
        if (g.id == "strong") {
            Text(
                stringResource(R.string.guide_keeper_title), style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 8.dp),
            )
            Text(stringResource(R.string.guide_keeper_body), style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.size(24.dp))
    }
}
