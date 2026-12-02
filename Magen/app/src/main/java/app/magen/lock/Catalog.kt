package app.magen.lock

import android.os.UserManager
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccessTime
import androidx.compose.material.icons.filled.Accessibility
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material.icons.filled.AdminPanelSettings
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BatteryFull
import androidx.compose.material.icons.filled.Bluetooth
import androidx.compose.material.icons.filled.Brightness6
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.ChildCare
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.DataUsage
import androidx.compose.material.icons.filled.DeveloperMode
import androidx.compose.material.icons.filled.Dns
import androidx.compose.material.icons.filled.DoNotDisturbOn
import androidx.compose.material.icons.filled.EnhancedEncryption
import androidx.compose.material.icons.filled.Extension
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Gesture
import androidx.compose.material.icons.filled.GetApp
import androidx.compose.material.icons.filled.Group
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.LocationOn
import androidx.compose.material.icons.filled.LocationSearching
import androidx.compose.material.icons.filled.Nfc
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Public
import androidx.compose.material.icons.filled.PushPin
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.ScreenLockPortrait
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.SignalCellularAlt
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.SystemUpdate
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.filled.Translate
import androidx.compose.material.icons.filled.Usb
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.Wallpaper
import androidx.compose.material.icons.filled.Widgets
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.filled.WifiTethering
import androidx.compose.material.icons.filled.VpnKey
import androidx.compose.ui.graphics.vector.ImageVector

enum class SGroup(@StringRes val title: Int) {
    CONNECT(R.string.grp_connect),
    PRIVACY(R.string.grp_privacy),
    APPS(R.string.grp_apps),
    DEVICE(R.string.grp_device),
    SYSTEM(R.string.grp_system),
}

/** A Settings area the user can restrict. [keywords] are page titles (English + Hebrew + common OEM names). */
class SettingsCat(
    val id: String,
    @StringRes val title: Int,
    val icon: ImageVector,
    val group: SGroup,
    val keywords: List<String>,
    /** Optional system-level user restriction applied when running as Device Owner. */
    val restriction: String?,
    /** Id of the main category this page belongs to; null for a main category. */
    val parent: String? = null,
    /** True when the page exists only on some manufacturers or Android versions. */
    val deviceSpecific: Boolean = false,
)

object Catalog {
    const val PLAY = "com.android.vending"

    val SETTINGS = setOf(
        "com.android.settings",
        "com.samsung.android.settings",
        "com.google.android.apps.wellbeing",
    )

    val INSTALLERS = setOf(
        "com.google.android.packageinstaller",
        "com.android.packageinstaller",
        "com.samsung.android.packageinstaller",
        "com.miui.packageinstaller",
    )

    /** Windows that appear on top of apps and must not count as "leaving" the app. */
    val TRANSIENT = setOf(
        "com.android.systemui",
        "android",
        "com.google.android.permissioncontroller",
        "com.android.permissioncontroller",
        "com.android.intentresolver",
    )

    /** Names under which Magen shows up in Settings and in installer dialogs. */
    val ownNames = listOf("magen", "מגן")

    // NOTE: these two must be declared before [settings], which reads them during initialisation.
    val adminPages = setOf(
        "device admin apps", "device admin app", "device admin",
        "אפליקציות לניהול המכשיר", "אפליקציות ניהול מכשיר", "אפליקציות מנהל מכשיר", "אפליקציית ניהול מכשיר",
    )

    val unknownSources = setOf(
        "install unknown apps", "special app access",
        "התקנת אפליקציות לא מוכרות", "התקנת אפליקציות לא ידועות", "גישה מיוחדת לאפליקציות", "אפליקציות לא מוכרות",
    )

    /** Button labels that mean "install a new app" in the Play Store. "Update" is deliberately absent. */
    val installWords = setOf("install", "התקנה", "התקן")

    private fun c(
        id: String,
        @StringRes title: Int,
        icon: ImageVector,
        group: SGroup,
        restriction: String?,
        vararg keywords: String,
    ) = SettingsCat(id, title, icon, group, keywords.toList(), restriction, parent = PARENTS[id])

    /** A sub-setting inherits the group and icon of its main category. */
    private fun s(
        id: String,
        parent: String,
        @StringRes title: Int,
        deviceSpecific: Boolean,
        vararg keywords: String,
    ): SettingsCat {
        val p = main.first { it.id == parent }
        return SettingsCat(id, title, p.icon, p.group, keywords.toList(), null, parent, deviceSpecific)
    }

    /** Existing pages that are shown under a main category instead of as separate entries. */
    private val PARENTS = mapOf(
        "wifi" to "network", "mobile" to "network", "hotspot" to "network", "datausage" to "network",
        "privatedns" to "network", "bluetooth" to "network", "nfc" to "network", "cast" to "network",
        "print" to "network", "usb" to "network", "vpn" to "network",
        "admin" to "security", "playprotect" to "security", "pinning" to "security",
        "credentials" to "security", "finddevice" to "security",
        "notificationaccess" to "specialaccess", "usageaccess" to "specialaccess",
        "displayover" to "specialaccess", "pip" to "specialaccess", "unknownapps" to "specialaccess",
        "screentimeout" to "display", "keyboard" to "language",
    )

    private val main: List<SettingsCat> = listOf(
        // ---- connectivity ----
        c("network", R.string.cat_network, Icons.Filled.Public, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_WIFI,
            "Network & internet", "Connections", "רשת ואינטרנט", "חיבורים"),
        c("wifi", R.string.cat_wifi, Icons.Filled.Wifi, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_WIFI,
            "Wi-Fi", "Internet", "אינטרנט"),
        c("mobile", R.string.cat_mobile, Icons.Filled.SignalCellularAlt, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_MOBILE_NETWORKS,
            "Mobile network", "SIMs", "SIM cards", "רשת סלולרית", "רשת ניידת", "כרטיסי SIM"),
        c("hotspot", R.string.cat_hotspot, Icons.Filled.WifiTethering, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_TETHERING,
            "Hotspot & tethering", "Hotspot", "Tethering", "נקודה חמה", "שיתוף אינטרנט", "נקודת אחיזה ושיתוף אינטרנט"),
        c("datausage", R.string.cat_datausage, Icons.Filled.DataUsage, SGroup.CONNECT, null,
            "Data usage", "Data Saver", "צריכת נתונים", "חיסכון בנתונים"),
        c("privatedns", R.string.cat_privatedns, Icons.Filled.Dns, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_PRIVATE_DNS,
            "Private DNS", "DNS פרטי"),
        c("bluetooth", R.string.cat_bluetooth, Icons.Filled.Bluetooth, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_BLUETOOTH,
            "Bluetooth", "Connected devices", "Connection preferences", "מכשירים מחוברים", "העדפות חיבור", "בלוטות׳"),
        c("nfc", R.string.cat_nfc, Icons.Filled.Nfc, SGroup.CONNECT, null,
            "NFC", "NFC and contactless payments"),
        c("cast", R.string.cat_cast, Icons.Filled.Cast, SGroup.CONNECT, null,
            "Cast", "Smart View", "שידור", "העברה"),
        c("print", R.string.cat_print, Icons.Filled.Print, SGroup.CONNECT, UserManager.DISALLOW_PRINTING,
            "Printing", "Print", "הדפסה"),
        c("usb", R.string.cat_usb, Icons.Filled.Usb, SGroup.CONNECT, UserManager.DISALLOW_USB_FILE_TRANSFER,
            "USB", "USB preferences", "העדפות USB"),
        c("vpn", R.string.cat_vpn, Icons.Filled.VpnKey, SGroup.CONNECT, UserManager.DISALLOW_CONFIG_VPN,
            "VPN"),

        // ---- security & privacy ----
        c("security", R.string.cat_security, Icons.Filled.Security, SGroup.PRIVACY, null,
            "Security", "Security & privacy", "Privacy", "Passwords & security", "אבטחה", "אבטחה ופרטיות", "פרטיות", "סיסמאות ואבטחה"),
        c("screenlock", R.string.cat_screenlock, Icons.Filled.ScreenLockPortrait, SGroup.PRIVACY, null,
            "Screen lock", "Choose screen lock", "Lock screen", "נעילת מסך", "מסך נעילה", "בחירת נעילת מסך"),
        c("biometrics", R.string.cat_biometrics, Icons.Filled.Fingerprint, SGroup.PRIVACY, null,
            "Fingerprint", "Face unlock", "Biometrics and security", "טביעת אצבע", "זיהוי פנים", "ביומטריה ואבטחה"),
        c("credentials", R.string.cat_credentials, Icons.Filled.EnhancedEncryption, SGroup.PRIVACY, UserManager.DISALLOW_CONFIG_CREDENTIALS,
            "Encryption & credentials", "Credential storage", "הצפנה ופרטי כניסה", "אחסון פרטי כניסה"),
        c("finddevice", R.string.cat_finddevice, Icons.Filled.LocationSearching, SGroup.PRIVACY, null,
            "Find My Device", "Find My Mobile", "Find Hub", "איתור המכשיר שלי"),
        c("admin", R.string.cat_admin, Icons.Filled.AdminPanelSettings, SGroup.PRIVACY, null,
            *adminPages.toTypedArray()),
        c("playprotect", R.string.cat_playprotect, Icons.Filled.VerifiedUser, SGroup.PRIVACY, null,
            "Google Play Protect", "Play Protect"),
        c("permissions", R.string.cat_permissions, Icons.Filled.Key, SGroup.PRIVACY, null,
            "Permission manager", "Permissions", "App permissions", "מנהל ההרשאות", "הרשאות", "הרשאות אפליקציה"),
        c("privacydash", R.string.cat_privacydash, Icons.Filled.PrivacyTip, SGroup.PRIVACY, null,
            "Privacy dashboard", "Privacy controls", "לוח בקרה לפרטיות", "פקדי פרטיות"),
        c("location", R.string.cat_location, Icons.Filled.LocationOn, SGroup.PRIVACY, UserManager.DISALLOW_CONFIG_LOCATION,
            "Location", "מיקום"),
        c("accounts", R.string.cat_accounts, Icons.Filled.AccountCircle, SGroup.PRIVACY, UserManager.DISALLOW_MODIFY_ACCOUNTS,
            "Accounts", "Passwords & accounts", "Passwords, passkeys & accounts", "Users & accounts", "Accounts and backup",
            "Add an account", "חשבונות", "סיסמאות וחשבונות", "חשבונות וגיבוי", "הוספת חשבון"),
        c("pinning", R.string.cat_pinning, Icons.Filled.PushPin, SGroup.PRIVACY, null,
            "App pinning", "Screen pinning", "הצמדת אפליקציה", "הצמדת מסך"),
        c("reset", R.string.cat_reset, Icons.Filled.RestartAlt, SGroup.PRIVACY, UserManager.DISALLOW_FACTORY_RESET,
            "Reset options", "Reset", "Factory reset", "Erase all data (factory reset)",
            "אפשרויות איפוס", "איפוס", "איפוס להגדרות היצרן"),

        // ---- apps ----
        c("apps", R.string.cat_apps, Icons.Filled.Apps, SGroup.APPS, UserManager.DISALLOW_APPS_CONTROL,
            "Apps", "App info", "All apps", "See all apps", "אפליקציות", "פרטי האפליקציה", "מידע על האפליקציה"),
        c("defaultapps", R.string.cat_defaultapps, Icons.Filled.Widgets, SGroup.APPS, null,
            "Default apps", "אפליקציות ברירת מחדל"),
        c("specialaccess", R.string.cat_specialaccess, Icons.Filled.Extension, SGroup.APPS, null,
            "Special app access", "גישה מיוחדת לאפליקציות"),
        c("autofill", R.string.cat_autofill, Icons.Filled.Key, SGroup.PRIVACY, null,
            "Autofill service", "Autofill", "שירות מילוי אוטומטי", "מילוי אוטומטי"),
        c("notificationaccess", R.string.cat_notificationaccess, Icons.Filled.Notifications, SGroup.APPS, null,
            "Device & app notifications", "Notification access", "גישה להתראות", "גישה להודעות"),
        c("usageaccess", R.string.cat_usageaccess, Icons.Filled.PrivacyTip, SGroup.APPS, null,
            "Usage access", "Usage data access", "גישה לנתוני שימוש", "גישה לשימוש באפליקציות"),
        c("displayover", R.string.cat_displayover, Icons.Filled.Apps, SGroup.APPS, null,
            "Display over other apps", "Appear on top", "הצגה מעל אפליקציות אחרות", "הופעה מעל"),
        c("pip", R.string.cat_pip, Icons.Filled.PhoneAndroid, SGroup.APPS, null,
            "Picture-in-picture", "תמונה בתוך תמונה"),
        c("screenrecord", R.string.cat_screenrecord, Icons.Filled.PhoneAndroid, SGroup.SYSTEM, null,
            "Screen record", "Screen recording", "הקלטת מסך", "מקליט מסך"),
        c("emergency", R.string.cat_emergency, Icons.Filled.Security, SGroup.PRIVACY, null,
            "Emergency SOS", "Emergency", "SOS לשעת חירום", "מצב חירום"),
        c("installapps", R.string.cat_installapps, Icons.Filled.GetApp, SGroup.APPS, null,
            "Install apps", "App installation", "התקנת אפליקציות", "התקן אפליקציות"),
        c("unknownapps", R.string.cat_unknownapps, Icons.Filled.GetApp, SGroup.APPS, null,
            *unknownSources.toTypedArray()),
        c("notifications", R.string.cat_notifications, Icons.Filled.Notifications, SGroup.APPS, null,
            "Notifications", "התראות"),
        c("battery", R.string.cat_battery, Icons.Filled.BatteryFull, SGroup.APPS, null,
            "Battery", "Battery and device care", "Battery Saver", "סוללה", "סוללה וטיפול במכשיר"),
        c("storage", R.string.cat_storage, Icons.Filled.Storage, SGroup.APPS, null,
            "Storage", "אחסון"),
        c("wellbeing", R.string.cat_wellbeing, Icons.Filled.ChildCare, SGroup.APPS, null,
            "Digital Wellbeing & parental controls", "Digital Wellbeing", "רווחה דיגיטלית ובקרת הורים", "רווחה דיגיטלית"),

        // ---- device ----
        c("display", R.string.cat_display, Icons.Filled.Brightness6, SGroup.DEVICE, UserManager.DISALLOW_CONFIG_BRIGHTNESS,
            "Display", "תצוגה"),
        c("screentimeout", R.string.cat_screentimeout, Icons.Filled.Timer, SGroup.DEVICE, UserManager.DISALLOW_CONFIG_SCREEN_TIMEOUT,
            "Screen timeout", "Sleep", "זמן קצוב לתפוגת המסך", "שינה"),
        c("sound", R.string.cat_sound, Icons.Filled.VolumeUp, SGroup.DEVICE, null,
            "Sound & vibration", "Sound", "Sounds and vibration", "צליל ורטט", "צלילים ורטט", "צליל"),
        c("dnd", R.string.cat_dnd, Icons.Filled.DoNotDisturbOn, SGroup.DEVICE, null,
            "Do Not Disturb", "נא לא להפריע"),
        c("wallpaper", R.string.cat_wallpaper, Icons.Filled.Wallpaper, SGroup.DEVICE, UserManager.DISALLOW_SET_WALLPAPER,
            "Wallpaper & style", "Wallpaper", "טפט וסגנון", "טפט"),
        c("about", R.string.cat_about, Icons.Filled.Info, SGroup.DEVICE, null,
            "About phone", "About device", "מידע על הטלפון", "אודות הטלפון"),

        // ---- system ----
        c("accessibility", R.string.cat_accessibility, Icons.Filled.Accessibility, SGroup.SYSTEM, null,
            "Accessibility", "נגישות"),
        c("developer", R.string.cat_developer, Icons.Filled.DeveloperMode, SGroup.SYSTEM, UserManager.DISALLOW_DEBUGGING_FEATURES,
            "Developer options", "אפשרויות למפתחים", "אפשרויות מפתח"),
        c("datetime", R.string.cat_datetime, Icons.Filled.AccessTime, SGroup.SYSTEM, UserManager.DISALLOW_CONFIG_DATE_TIME,
            "Date & time", "תאריך ושעה"),
        c("language", R.string.cat_language, Icons.Filled.Translate, SGroup.SYSTEM, UserManager.DISALLOW_CONFIG_LOCALE,
            "Languages & input", "Language & input", "Languages", "שפות וקלט", "שפה והקלדה", "שפות"),
        c("keyboard", R.string.cat_keyboard, Icons.Filled.Keyboard, SGroup.SYSTEM, null,
            "On-screen keyboard", "Keyboard", "Physical keyboard", "מקלדת וירטואלית", "מקלדת"),
        c("gestures", R.string.cat_gestures, Icons.Filled.Gesture, SGroup.SYSTEM, null,
            "Gestures", "System navigation", "תנועות", "ניווט במערכת"),
        c("backup", R.string.cat_backup, Icons.Filled.Backup, SGroup.SYSTEM, null,
            "Backup", "Backup & restore", "גיבוי", "גיבוי ושחזור"),
        c("update", R.string.cat_update, Icons.Filled.SystemUpdate, SGroup.SYSTEM, null,
            "System update", "Software update", "עדכון מערכת", "עדכון תוכנה"),
        c("users", R.string.cat_users, Icons.Filled.Group, SGroup.SYSTEM, UserManager.DISALLOW_ADD_USER,
            "Users", "Multiple users", "משתמשים", "מספר משתמשים"),
        c("google", R.string.cat_google, Icons.Filled.Cloud, SGroup.SYSTEM, null,
            "Google", "Google services & preferences", "שירותים והעדפות של Google"),
        c("system", R.string.cat_system, Icons.Filled.PhoneAndroid, SGroup.SYSTEM, null,
            "System", "General management", "Additional settings", "מערכת", "ניהול כללי", "הגדרות נוספות"),
    )

    val settings: List<SettingsCat> = main + listOf(
        // ---- sub-settings (generated from the Android Settings structure; oem=true: only on some devices) ----
        s("airplane", "network", R.string.cat_airplane, false, "Airplane mode", "מצב טיסה", "Flight mode"),
        s("wifiprefs", "network", R.string.cat_wifiprefs, false, "Wi-Fi preferences", "העדפות Wi-Fi", "Network preferences", "Wi-Fi settings"),
        s("savednetworks", "network", R.string.cat_savednetworks, false, "Saved networks", "רשתות שמורות"),
        s("addnetwork", "network", R.string.cat_addnetwork, false, "Add network", "הוספת רשת"),
        s("wifidirect", "network", R.string.cat_wifidirect, false, "Wi-Fi Direct"),
        s("wifidetails", "network", R.string.cat_wifidetails, false, "Network details", "פרטי הרשת"),
        s("usbtether", "network", R.string.cat_usbtether, false, "USB tethering", "שיתוף אינטרנט באמצעות USB"),
        s("bttether", "network", R.string.cat_bttether, false, "Bluetooth tethering", "שיתוף אינטרנט באמצעות בלוטות׳"),
        s("wifihotspot", "network", R.string.cat_wifihotspot, false, "Wi-Fi hotspot", "נקודה חמה של Wi-Fi", "Portable Wi-Fi hotspot", "Mobile Hotspot"),
        s("datawarning", "network", R.string.cat_datawarning, false, "Data warning & limit", "אזהרה ומגבלת נתונים", "App data usage", "Billing cycle"),
        s("roaming", "network", R.string.cat_roaming, false, "Data roaming", "נדידה", "Roaming"),
        s("apn", "network", R.string.cat_apn, false, "Access Point Names", "שמות נקודות גישה", "APN", "Access point names"),
        s("preferrednet", "network", R.string.cat_preferrednet, false, "Preferred network type", "סוג רשת מועדף", "Network mode"),
        s("wificalling", "network", R.string.cat_wificalling, false, "Wi-Fi calling", "שיחות Wi-Fi", "Wi-Fi Calling"),
        s("volte", "network", R.string.cat_volte, false, "VoLTE and 4G/5G calling", "שיחות 4G ו-VoLTE", "VoLTE", "Advanced Calling", "Enhanced 4G LTE Mode"),
        s("esim", "network", R.string.cat_esim, false, "eSIM manager", "ניהול eSIM", "Download a new SIM", "Add eSIM"),
        s("carriernet", "network", R.string.cat_carriernet, false, "Network operators", "ספקי רשת", "Choose network automatically"),
        s("proxy", "network", R.string.cat_proxy, false, "Proxy", "פרוקסי"),
        s("ethernet", "network", R.string.cat_ethernet, false, "Ethernet", "Ethernet tethering"),
        s("adaptiveconn", "network", R.string.cat_adaptiveconn, false, "Adaptive connectivity", "קישוריות מסתגלת"),
        s("uwb", "network", R.string.cat_uwb, false, "Ultra-Wideband (UWB)"),
        s("nearbyshare", "network", R.string.cat_nearbyshare, false, "Quick Share", "שיתוף מהיר", "Nearby Share", "Nearby device sharing"),
        s("btpair", "network", R.string.cat_btpair, false, "Pair new device", "התאמת מכשיר חדש"),
        s("btprev", "network", R.string.cat_btprev, false, "Previously connected devices", "מכשירים שחוברו בעבר"),
        s("audiosharing", "network", R.string.cat_audiosharing, false, "Audio Sharing", "שיתוף אודיו", "Auracast"),
        s("androidauto", "network", R.string.cat_androidauto, false, "Android Auto"),
        s("nfcpay", "network", R.string.cat_nfcpay, false, "Contactless payments", "תשלום ללא מגע", "Tap & pay", "Default payment app"),
        s("satellite", "network", R.string.cat_satellite, true, "Satellite connectivity", "קישוריות לווין", "Satellite SOS", "Satellite messaging"),
        s("smartnetwork", "network", R.string.cat_smartnetwork, true, "Smart network switch", "מעבר חכם בין רשתות", "Adaptive Wi-Fi", "Switch to mobile data"),
        s("mobilehotspotsam", "network", R.string.cat_mobilehotspotsam, true, "Mobile Hotspot and Tethering", "נקודה חמה ושיתוף אינטרנט"),
        s("dataminimizer", "network", R.string.cat_dataminimizer, true, "Mobile data usage", "צריכת נתונים סלולריים", "Data usage", "Mobile data"),
        s("screenlockopts", "screenlock", R.string.cat_screenlockopts, false, "Lock screen preferences", "העדפות מסך נעילה", "Lock screen settings"),
        s("locknotif", "screenlock", R.string.cat_locknotif, false, "Notifications on lock screen", "התראות במסך הנעילה", "Lock screen notifications"),
        s("lockmessage", "screenlock", R.string.cat_lockmessage, false, "Add text on lock screen", "הוספת טקסט במסך הנעילה", "Lock screen message", "Lock screen text"),
        s("lockwallet", "screenlock", R.string.cat_lockwallet, false, "Wallet on lock screen", "ארנק במסך הנעילה", "Show wallet", "Show device controls"),
        s("smartlock", "screenlock", R.string.cat_smartlock, false, "Smart Lock", "Extend Unlock", "Trusted places", "Trusted devices", "On-body detection"),
        s("powerlock", "screenlock", R.string.cat_powerlock, false, "Power button instantly locks", "כפתור ההפעלה נועל מיד", "Lock after screen timeout"),
        s("lockshortcuts", "screenlock", R.string.cat_lockshortcuts, false, "Lock screen shortcuts", "קיצורי דרך במסך הנעילה", "Shortcuts"),
        s("lockclock", "screenlock", R.string.cat_lockclock, true, "Clock style on lock screen", "סגנון שעון במסך הנעילה", "Clock style", "Double-line clock"),
        s("lockaod", "screenlock", R.string.cat_lockaod, true, "Always On Display", "תצוגה קבועה", "Always-on display", "Ambient display"),
        s("setpin", "screenlock", R.string.cat_setpin, false, "Choose your PIN", "בחירת קוד PIN", "Choose your pattern", "Choose your password"),
        s("faceunlock", "biometrics", R.string.cat_faceunlock, false, "Face Unlock", "זיהוי פנים", "Face unlock", "Face recognition"),
        s("fingerprintunlock", "biometrics", R.string.cat_fingerprintunlock, false, "Fingerprint Unlock", "פתיחה בטביעת אצבע", "Fingerprints", "Fingerprint settings"),
        s("addfingerprint", "biometrics", R.string.cat_addfingerprint, false, "Add fingerprint", "הוספת טביעת אצבע", "Set up fingerprint"),
        s("facefinger", "biometrics", R.string.cat_facefinger, false, "Face & fingerprint unlock", "פתיחה בזיהוי פנים וטביעת אצבע"),
        s("biometricprefs", "biometrics", R.string.cat_biometricprefs, true, "Biometric preferences", "העדפות ביומטריות", "Biometrics preferences"),
        s("secupdate", "security", R.string.cat_secupdate, false, "Security update", "עדכון אבטחה", "Security patch level"),
        s("playsysupdate", "security", R.string.cat_playsysupdate, false, "Google Play system update", "עדכון מערכת Google Play"),
        s("securitycheck", "security", R.string.cat_securitycheck, false, "Security checkup", "בדיקת אבטחה", "Security status", "Safety check"),
        s("advsecurity", "security", R.string.cat_advsecurity, false, "More security & privacy", "אבטחה ופרטיות נוספות", "More security settings", "Advanced settings", "Other security settings"),
        s("simlock", "security", R.string.cat_simlock, false, "SIM card lock", "נעילת כרטיס SIM", "Set up SIM card lock", "SIM lock"),
        s("trustedcreds", "security", R.string.cat_trustedcreds, false, "Trusted credentials", "אישורים מהימנים", "Trusted certificates"),
        s("usercreds", "security", R.string.cat_usercreds, false, "User credentials", "פרטי כניסה של משתמש", "View security certificates"),
        s("installcert", "security", R.string.cat_installcert, false, "Install a certificate", "התקנת אישור", "Install from storage", "Install certificates from storage"),
        s("trustagents", "security", R.string.cat_trustagents, false, "Trust agents", "סוכני אמון", "Trust agent"),
        s("appsecurity", "security", R.string.cat_appsecurity, false, "App security", "אבטחת אפליקציות", "Scan apps with Play Protect", "Improve harmful app detection"),
        s("securefolder", "security", R.string.cat_securefolder, true, "Secure Folder", "תיקייה מאובטחת", "Private Space", "Private space", "Secure folder"),
        s("securestartup", "security", R.string.cat_securestartup, true, "Secure startup", "הפעלה מאובטחת", "Secure start-up"),
        s("adsprivacy", "privacydash", R.string.cat_adsprivacy, false, "Ads", "מודעות", "Ad privacy", "Ads personalization", "Delete advertising ID", "Advertising ID"),
        s("usagediag", "privacydash", R.string.cat_usagediag, false, "Usage & diagnostics", "שימוש ואבחון", "Send usage and diagnostic data", "Diagnostics"),
        s("showpasswords", "privacydash", R.string.cat_showpasswords, false, "Show passwords", "הצגת סיסמאות"),
        s("clipboardaccess", "privacydash", R.string.cat_clipboardaccess, false, "Show clipboard access", "הצגת גישה ללוח", "Clipboard"),
        s("cameraaccess", "privacydash", R.string.cat_cameraaccess, false, "Camera access", "גישה למצלמה", "Camera privacy"),
        s("micaccess", "privacydash", R.string.cat_micaccess, false, "Microphone access", "גישה למיקרופון", "Microphone privacy"),
        s("privacysandbox", "privacydash", R.string.cat_privacysandbox, false, "Privacy Sandbox", "Ad topics", "Ad measurement"),
        s("activitycontrols", "privacydash", R.string.cat_activitycontrols, false, "Activity controls", "פקדי פעילות", "Web & App Activity"),
        s("personalize", "privacydash", R.string.cat_personalize, false, "Personalization service", "שירותי התאמה אישית", "Android System Intelligence", "Personalization services"),
        s("safetyemerg", "emergency", R.string.cat_safetyemerg, false, "Safety & emergency", "בטיחות וחירום", "Emergency information", "Emergency contacts", "Medical information"),
        s("wea", "emergency", R.string.cat_wea, false, "Wireless emergency alerts", "התרעות חירום אלחוטיות", "Emergency alerts"),
        s("locapps", "location", R.string.cat_locapps, false, "App location permissions", "הרשאות מיקום לאפליקציות", "App access to location", "Location permissions"),
        s("locservices", "location", R.string.cat_locservices, false, "Location services", "שירותי מיקום"),
        s("locaccuracy", "location", R.string.cat_locaccuracy, false, "Google Location Accuracy", "דיוק מיקום של Google", "Improve Location Accuracy"),
        s("locscanning", "location", R.string.cat_locscanning, false, "Wi-Fi and Bluetooth scanning", "סריקת Wi-Fi ובלוטות׳", "Scanning", "Bluetooth scanning"),
        s("locrecent", "location", R.string.cat_locrecent, false, "Recent location requests", "בקשות מיקום אחרונות", "Recent access"),
        s("locsharing", "location", R.string.cat_locsharing, false, "Location Sharing", "שיתוף מיקום", "Google Location Sharing"),
        s("locemerg", "location", R.string.cat_locemerg, false, "Emergency Location Service", "שירות מיקום לשעת חירום", "Google Emergency Location Service"),
        s("loctimeline", "location", R.string.cat_loctimeline, false, "Location History", "היסטוריית מיקומים", "Timeline"),
        s("addaccount", "accounts", R.string.cat_addaccount, false, "Add an account", "הוספת חשבון", "Add account"),
        s("autosync", "accounts", R.string.cat_autosync, false, "Automatically sync data", "סנכרון נתונים אוטומטי", "Auto-sync data"),
        s("googleaccount", "accounts", R.string.cat_googleaccount, false, "Google account", "חשבון Google", "Manage your Google Account"),
        s("workprofile", "accounts", R.string.cat_workprofile, false, "Work profile", "פרופיל עבודה", "Work settings"),
        s("appsunused", "apps", R.string.cat_appsunused, false, "Unused apps", "אפליקציות שלא בשימוש", "Pause app activity if unused", "Remove permissions and free up space"),
        s("applinks", "defaultapps", R.string.cat_applinks, false, "Opening links", "פתיחת קישורים", "Open by default", "Open supported links", "Open links in apps"),
        s("defbrowser", "defaultapps", R.string.cat_defbrowser, false, "Browser app", "אפליקציית דפדפן", "Default browser", "Default browser app"),
        s("defphone", "defaultapps", R.string.cat_defphone, false, "Phone app", "אפליקציית טלפון", "Default phone app", "Default dialer"),
        s("defsms", "defaultapps", R.string.cat_defsms, false, "SMS app", "אפליקציית SMS", "Default SMS app"),
        s("defhome", "defaultapps", R.string.cat_defhome, false, "Home app", "אפליקציית מסך הבית", "Default home app"),
        s("defassistant", "defaultapps", R.string.cat_defassistant, false, "Digital assistant app", "אפליקציית עוזר דיגיטלי", "Assist & voice input", "Digital assistant"),
        s("defcallerid", "defaultapps", R.string.cat_defcallerid, false, "Caller ID & spam", "זיהוי מתקשר וספאם", "Caller ID and spam"),
        s("defnav", "defaultapps", R.string.cat_defnav, false, "Navigation app", "אפליקציית ניווט"),
        s("alarmsreminders", "specialaccess", R.string.cat_alarmsreminders, false, "Alarms & reminders", "שעוני עצר ותזכורות", "Alarms and reminders", "Schedule exact alarms"),
        s("allfiles", "specialaccess", R.string.cat_allfiles, false, "All files access", "גישה לכל הקבצים", "Manage all files"),
        s("batteryopt", "specialaccess", R.string.cat_batteryopt, false, "Battery optimization", "אופטימיזציית סוללה", "Optimize battery usage", "Battery optimisation"),
        s("unrestricteddata", "specialaccess", R.string.cat_unrestricteddata, false, "Unrestricted data", "נתונים בלתי מוגבלים", "Data Saver exemption", "Unrestricted data access"),
        s("dndaccess", "specialaccess", R.string.cat_dndaccess, false, "Do Not Disturb access", "גישה למצב נא לא להפריע"),
        s("mediamgmt", "specialaccess", R.string.cat_mediamgmt, false, "Media management apps", "אפליקציות לניהול מדיה"),
        s("modifysystem", "specialaccess", R.string.cat_modifysystem, false, "Modify system settings", "שינוי הגדרות מערכת", "Write system settings"),
        s("premiumsms", "specialaccess", R.string.cat_premiumsms, false, "Premium SMS access", "גישה ל-SMS בתשלום"),
        s("wificontrol", "specialaccess", R.string.cat_wificontrol, false, "Wi-Fi control", "שליטה ב-Wi-Fi"),
        s("vrhelper", "specialaccess", R.string.cat_vrhelper, false, "VR helper services", "שירותי עזר ל-VR"),
        s("fullscreenint", "specialaccess", R.string.cat_fullscreenint, false, "Full-screen notifications", "התראות במסך מלא", "Full screen intents"),
        s("exactalarm", "specialaccess", R.string.cat_exactalarm, false, "Exact alarms", "התראות מדויקות"),
        s("nearbyperm", "specialaccess", R.string.cat_nearbyperm, false, "Nearby devices", "מכשירים בקרבת מקום", "Nearby devices access"),
        s("notifhistory", "notifications", R.string.cat_notifhistory, false, "Notification history", "היסטוריית התראות"),
        s("notifconv", "notifications", R.string.cat_notifconv, false, "Conversations", "שיחות", "Conversation notifications"),
        s("notifbubbles", "notifications", R.string.cat_notifbubbles, false, "Bubbles", "בועות"),
        s("notifbadges", "notifications", R.string.cat_notifbadges, false, "Notification badges", "תגי התראה", "App icon badges", "Badges"),
        s("notifcooldown", "notifications", R.string.cat_notifcooldown, false, "Notification cooldown", "הפחתת התראות"),
        s("notifsnooze", "notifications", R.string.cat_notifsnooze, false, "Allow notification snoozing", "אפשר נדנוד התראות", "Snooze"),
        s("notifassist", "notifications", R.string.cat_notifassist, false, "Enhanced notifications", "התראות משופרות", "Adaptive notifications"),
        s("adaptivebattery", "battery", R.string.cat_adaptivebattery, false, "Adaptive Battery", "סוללה מסתגלת", "Adaptive preferences"),
        s("batterypct", "battery", R.string.cat_batterypct, false, "Battery percentage", "אחוזי סוללה", "Show battery percentage"),
        s("batteryusage", "battery", R.string.cat_batteryusage, false, "Battery usage", "שימוש בסוללה"),
        s("batteryopt2", "battery", R.string.cat_batteryopt2, true, "Background usage limits", "מגבלות שימוש ברקע", "Sleeping apps", "Deep sleeping apps", "Never sleeping apps"),
        s("batterycharge", "battery", R.string.cat_batterycharge, false, "Adaptive charging", "טעינה מסתגלת", "Charging optimization", "Battery protection", "Protect battery"),
        s("batteryhealth", "battery", R.string.cat_batteryhealth, false, "Battery health", "תקינות הסוללה", "Battery information", "Battery Health"),
        s("devicecare", "battery", R.string.cat_devicecare, true, "Device care", "טיפול במכשיר", "Optimize now"),
        s("storagemgr", "storage", R.string.cat_storagemgr, false, "Storage manager", "מנהל האחסון", "Smart Storage"),
        s("freespace", "storage", R.string.cat_freespace, false, "Free up space", "פינוי מקום"),
        s("internalstorage", "storage", R.string.cat_internalstorage, false, "Internal storage", "אחסון פנימי"),
        s("sdcard", "storage", R.string.cat_sdcard, false, "SD card", "כרטיס SD", "Portable storage"),
        s("wbbedtime", "wellbeing", R.string.cat_wbbedtime, false, "Bedtime mode", "מצב שעת שינה", "Bedtime"),
        s("wbfocus", "wellbeing", R.string.cat_wbfocus, false, "Focus mode", "מצב ריכוז"),
        s("wbparental", "wellbeing", R.string.cat_wbparental, false, "Parental controls", "בקרת הורים", "Family Link"),
        s("wbtimers", "wellbeing", R.string.cat_wbtimers, false, "App timers", "טיימרים לאפליקציות"),
        s("brightness", "display", R.string.cat_brightness, false, "Brightness level", "רמת בהירות", "Adaptive brightness", "Brightness"),
        s("darktheme", "display", R.string.cat_darktheme, false, "Dark theme", "ערכת נושא כהה", "Dark mode"),
        s("nightlight", "display", R.string.cat_nightlight, false, "Night Light", "תאורת לילה", "Night light", "Blue light filter", "Eye Comfort Shield"),
        s("fontsize", "display", R.string.cat_fontsize, false, "Display size and text", "גודל תצוגה וטקסט", "Font size", "Font size and style", "Screen zoom", "Display size"),
        s("resolution", "display", R.string.cat_resolution, true, "Screen resolution", "רזולוציית מסך"),
        s("screensaver", "display", R.string.cat_screensaver, false, "Screen saver", "שומר מסך", "Screensaver"),
        s("refreshrate", "display", R.string.cat_refreshrate, false, "Smooth display", "תצוגה חלקה", "Refresh rate", "Motion smoothness"),
        s("autorotate", "display", R.string.cat_autorotate, false, "Auto-rotate screen", "סיבוב אוטומטי של המסך", "Auto-rotate"),
        s("liftwake", "display", R.string.cat_liftwake, false, "Lift to wake", "הרמה להפעלת המסך", "Tap to check phone"),
        s("navbar", "display", R.string.cat_navbar, true, "Navigation bar", "סרגל ניווט"),
        s("edgepanels", "display", R.string.cat_edgepanels, true, "Edge panels", "לוחות קצה", "Edge screen"),
        s("flashnotif", "display", R.string.cat_flashnotif, false, "Flash notification", "התראת הבהוב", "Camera flash notification"),
        s("mediavol", "sound", R.string.cat_mediavol, false, "Media volume", "עוצמת מדיה"),
        s("ringtone", "sound", R.string.cat_ringtone, false, "Phone ringtone", "רינגטון", "Ringtone"),
        s("notifsound", "sound", R.string.cat_notifsound, false, "Default notification sound", "צליל התראה ברירת מחדל", "Notification sound"),
        s("alarmsound", "sound", R.string.cat_alarmsound, false, "Default alarm sound", "צליל התעוררות ברירת מחדל", "Alarm sound"),
        s("vibration", "sound", R.string.cat_vibration, false, "Vibration & haptics", "רטט ומשוב מישוש", "Vibration", "Vibration and haptic feedback"),
        s("touchsounds", "sound", R.string.cat_touchsounds, false, "Other sounds and vibrations", "צלילים ורטט נוספים", "Dial pad tones", "Touch sounds", "Screen locking sound", "Charging sounds"),
        s("livecaption", "sound", R.string.cat_livecaption, false, "Live Caption", "כתוביות חיות", "Live caption"),
        s("dolby", "sound", R.string.cat_dolby, true, "Sound quality and effects", "איכות הצליל ואפקטים", "Dolby Atmos", "Equalizer"),
        s("soundassistant", "sound", R.string.cat_soundassistant, true, "Sound assistant", "עוזר קול"),
        s("devicename", "about", R.string.cat_devicename, false, "Device name", "שם המכשיר"),
        s("androidver", "about", R.string.cat_androidver, false, "Android version", "גרסת Android", "Software information"),
        s("imei", "about", R.string.cat_imei, false, "IMEI", "Device identifiers", "SIM status", "Phone number"),
        s("hardwareinfo", "about", R.string.cat_hardwareinfo, false, "Model & hardware", "דגם וחומרה", "Hardware information"),
        s("legalinfo", "about", R.string.cat_legalinfo, false, "Legal information", "מידע משפטי", "Legal & regulatory", "Regulatory labels"),
        s("buildnumber", "about", R.string.cat_buildnumber, false, "Build number", "מספר מבנה"),
        s("statusinfo", "about", R.string.cat_statusinfo, false, "Status information", "פרטי מצב"),
        s("talkback", "accessibility", R.string.cat_talkback, false, "TalkBack"),
        s("selecttospeak", "accessibility", R.string.cat_selecttospeak, false, "Select to Speak", "בחירה להקראה"),
        s("switchaccess", "accessibility", R.string.cat_switchaccess, false, "Switch Access"),
        s("voiceaccess", "accessibility", R.string.cat_voiceaccess, false, "Voice Access"),
        s("magnification", "accessibility", R.string.cat_magnification, false, "Magnification", "הגדלה"),
        s("textdisplay", "accessibility", R.string.cat_textdisplay, false, "Text and display", "טקסט ותצוגה", "Color and motion"),
        s("colorinversion", "accessibility", R.string.cat_colorinversion, false, "Color inversion", "היפוך צבעים", "Color correction", "Extra dim"),
        s("captions", "accessibility", R.string.cat_captions, false, "Caption preferences", "העדפות כתוביות", "Captions"),
        s("hearing", "accessibility", R.string.cat_hearing, false, "Hearing aids", "מכשירי שמיעה", "Hearing devices", "Audio adjustment"),
        s("monoaudio", "accessibility", R.string.cat_monoaudio, false, "Mono audio", "אודיו מונו"),
        s("a11ymenu", "accessibility", R.string.cat_a11ymenu, false, "Accessibility Menu", "תפריט נגישות"),
        s("timingctl", "accessibility", R.string.cat_timingctl, false, "Time to take action", "זמן לביצוע פעולה", "Accessibility timeout", "Touch & hold delay"),
        s("a11yshortcut", "accessibility", R.string.cat_a11yshortcut, false, "Accessibility shortcut", "קיצור דרך לנגישות"),
        s("a11yinstalled", "accessibility", R.string.cat_a11yinstalled, false, "Installed apps", "אפליקציות מותקנות", "Downloaded apps", "Downloaded services"),
        s("removeanim", "accessibility", R.string.cat_removeanim, false, "Remove animations", "הסרת אנימציות"),
        s("usbdebug", "developer", R.string.cat_usbdebug, false, "USB debugging", "ניפוי באגים ב-USB"),
        s("wirelessdebug", "developer", R.string.cat_wirelessdebug, false, "Wireless debugging", "ניפוי באגים אלחוטי"),
        s("oemunlock", "developer", R.string.cat_oemunlock, false, "OEM unlocking", "ביטול נעילת OEM"),
        s("stayawake", "developer", R.string.cat_stayawake, false, "Stay awake", "השארת המסך דלוק"),
        s("mocklocation", "developer", R.string.cat_mocklocation, false, "Select mock location app", "בחירת אפליקציית מיקום מדומה", "Mock location app"),
        s("bugreport", "developer", R.string.cat_bugreport, false, "Bug report", "דוח באגים", "Take bug report"),
        s("runningservices", "developer", R.string.cat_runningservices, false, "Running services", "שירותים פועלים"),
        s("animscale", "developer", R.string.cat_animscale, false, "Window animation scale", "קנה מידה של אנימציית חלון", "Animation scale"),
        s("autotime", "datetime", R.string.cat_autotime, false, "Set time automatically", "הגדרת שעה אוטומטית", "Use network-provided time", "Automatic date & time"),
        s("autozone", "datetime", R.string.cat_autozone, false, "Set time zone automatically", "הגדרת אזור זמן אוטומטית", "Automatic time zone"),
        s("settimezone", "datetime", R.string.cat_settimezone, false, "Select time zone", "בחירת אזור זמן", "Time zone"),
        s("setdate", "datetime", R.string.cat_setdate, false, "Set date", "הגדרת תאריך"),
        s("settime", "datetime", R.string.cat_settime, false, "Set time", "הגדרת שעה"),
        s("time24", "datetime", R.string.cat_time24, false, "Use 24-hour format", "שימוש בפורמט 24 שעות", "24-hour format"),
        s("syslang", "language", R.string.cat_syslang, false, "System languages", "שפות מערכת", "Add a language"),
        s("applang", "language", R.string.cat_applang, false, "App languages", "שפות אפליקציות"),
        s("regionpref", "language", R.string.cat_regionpref, false, "Regional preferences", "העדפות אזוריות", "Temperature", "First day of week", "Numbers"),
        s("voiceinput", "language", R.string.cat_voiceinput, false, "Voice input", "קלט קולי", "Text-to-speech output"),
        s("ttsoutput", "language", R.string.cat_ttsoutput, false, "Text-to-speech output", "פלט טקסט לדיבור"),
        s("pointerspeed", "language", R.string.cat_pointerspeed, false, "Pointer speed", "מהירות מצביע"),
        s("dictionary", "language", R.string.cat_dictionary, false, "Personal dictionary", "מילון אישי"),
        s("spellcheck", "language", R.string.cat_spellcheck, false, "Spell checker", "בודק איות"),
        s("managekeyboards", "language", R.string.cat_managekeyboards, false, "Manage keyboards", "ניהול מקלדות", "Virtual keyboard", "Current keyboard"),
        s("keyshortcuts", "language", R.string.cat_keyshortcuts, false, "Keyboard shortcuts", "קיצורי מקלדת"),
        s("gesturenav", "gestures", R.string.cat_gesturenav, false, "Gesture navigation", "ניווט באמצעות תנועות", "System navigation"),
        s("buttonnav", "gestures", R.string.cat_buttonnav, false, "3-button navigation", "ניווט בשלושה לחצנים"),
        s("quicktap", "gestures", R.string.cat_quicktap, false, "Quick Tap", "הקשה מהירה"),
        s("powermenu", "gestures", R.string.cat_powermenu, false, "Press and hold power button", "לחיצה ארוכה על לחצן ההפעלה", "Power button menu"),
        s("doublepower", "gestures", R.string.cat_doublepower, false, "Quick tap to open camera", "פתיחת המצלמה בלחיצה כפולה", "Jump to camera", "Open camera"),
        s("flipcam", "gestures", R.string.cat_flipcam, false, "Double twist for selfie", "סיבוב כפול לסלפי", "Flip camera for selfie"),
        s("backupnow", "backup", R.string.cat_backupnow, false, "Back up now", "גיבוי עכשיו", "Back up by Google One", "Google One backup"),
        s("backupdata", "backup", R.string.cat_backupdata, false, "Backup data", "נתוני גיבוי", "Automatic restore"),
        s("samsungcloud", "backup", R.string.cat_samsungcloud, true, "Samsung Cloud", "Smart Switch"),
        s("sysupdatedl", "update", R.string.cat_sysupdatedl, true, "Software update", "עדכון תוכנה", "Download and install", "Auto download over Wi-Fi"),
        s("adduser", "users", R.string.cat_adduser, false, "Add user", "הוספת משתמש", "Add users from lock screen"),
        s("guest", "users", R.string.cat_guest, false, "Guest", "אורח", "Add guest", "Delete guest activity", "Guest user"),
        s("ownerinfo", "users", R.string.cat_ownerinfo, false, "Owner info", "פרטי הבעלים", "Emergency information"),
        s("googleservices", "google", R.string.cat_googleservices, false, "Google services", "שירותי Google", "Set up & restore", "Devices & sharing"),
        s("googleautofill", "google", R.string.cat_googleautofill, false, "Autofill with Google", "מילוי אוטומטי עם Google"),
        s("resetnetwork", "reset", R.string.cat_resetnetwork, false, "Reset Wi-Fi, mobile & Bluetooth", "איפוס Wi-Fi, נתונים סלולריים ובלוטות׳", "Reset network settings"),
        s("resetapp", "reset", R.string.cat_resetapp, false, "Reset app preferences", "איפוס העדפות אפליקציות"),
    )

    val byId = settings.associateBy { it.id }

    /** Sub-settings per main category, in catalog order. */
    val children: Map<String, List<SettingsCat>> = settings.filter { it.parent != null }.groupBy { it.parent!! }

    /** Lower-cases and strips bidi marks / odd hyphens so labels compare reliably. */
    fun norm(s: String): String =
        s.lowercase()
            .replace(Regex("[\\u200e\\u200f\\u202a-\\u202e\\u2066-\\u2069\\u00a0]"), " ")
            .replace('‑', '-')
            .replace('‐', '-')
            .replace(Regex("\\s+"), " ")
            .trim()
}
