package app.magen.lock.ui

import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Backup
import androidx.compose.material.icons.outlined.BugReport
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.ui.res.stringResource
import app.magen.lock.Updater
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Check
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Backup
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.PrivacyTip
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.magen.lock.Bio
import app.magen.lock.R
import app.magen.lock.Store
import app.magen.lock.ExtrasStore
import app.magen.lock.ExtrasRuntime
import app.magen.lock.EventLog

private data class SettingsCategory(
    val id: String,
    val title: String,
    val summary: String,
    val icon: ImageVector,
)

/** One searchable setting, so a search finds the single option and not only its category. */
private data class SettingEntry(val category: String, val title: String, val summary: String = "")

private val ENTRIES = listOf(
    SettingEntry("appearance", "ערכת נושא", "בהיר, כהה או לפי הגדרות המכשיר"),
    SettingEntry("appearance", "שפת האפליקציה", "החלפה מיידית בין עברית לאנגלית"),
    SettingEntry("appearance", "הפעלת אנימציות"),
    SettingEntry("appearance", "סרגל תחתון", "מיקום הניווט"),
    SettingEntry("appearance", "סרגל עליון", "מיקום הניווט"),
    SettingEntry("appearance", "תפריט צד", "מיקום הניווט"),
    SettingEntry("security", "שינוי קוד PIN"),
    SettingEntry("security", "יצירת קוד שחזור", "קוד חד־פעמי למקרה ששוכחים את הקוד הראשי"),
    SettingEntry("security", "זיהוי ביומטרי", "פתיחה באמצעות מנגנון הזיהוי של המכשיר"),
    SettingEntry("notifications", "הרשאת התראות ב־Android"),
    SettingEntry("notifications", "הגדרות התראות", "צליל, רטט וחשיבות"),
    SettingEntry("backup", "יצירת גיבוי"),
    SettingEntry("backup", "שחזור מגיבוי"),
    SettingEntry("about", "עדכון האפליקציה", "בדיקה והתקנה של גרסה חדשה"),
    SettingEntry("about", "עזרה ומדריכים"),
    SettingEntry("release", "שחרור Device Owner"),
    SettingEntry("release", "הסרת מגן", "הסרה מהמכשיר"),
    SettingEntry("release", "Magen Keeper", "העברה ל־Keeper"),
)

@Composable
fun SettingsHub(
    onChangePin: () -> Unit,
    onRecovery: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenProtection: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var query by rememberSaveable { mutableStateOf("") }
    val seenNav = remember { NavReset.tick }
    androidx.compose.runtime.LaunchedEffect(NavReset.tick) { if (NavReset.tick != seenNav) { selected = null; query = "" } }
    androidx.compose.runtime.LaunchedEffect(Session.settingsTarget) {
        Session.settingsTarget?.let { selected = it; Session.settingsTarget = null }
    }
    val categories = remember {
        listOf(
            SettingsCategory("appearance", "מראה ושפה", "ערכת נושא, שפה, כיוון כתיבה והנפשות", Icons.Outlined.Palette),
            SettingsCategory("security", "אבטחה וכניסה", "קוד אישי, שחזור וזיהוי ביומטרי", Icons.Outlined.Lock),
            SettingsCategory("notifications", "התראות", "הרשאות והתראות הגנה", Icons.Outlined.Notifications),
            SettingsCategory("privacy", "פרטיות", "מידע מקומי, שיתוף ונתוני אבחון", Icons.Outlined.PrivacyTip),
            SettingsCategory("backup", "גיבוי ושחזור", "שמירת הגדרות ושחזור בטוח", Icons.Outlined.Backup),
            SettingsCategory("about", "מידע על מגן", "גרסה, עדכון, עזרה וקרדיט", Icons.Outlined.Info),
            SettingsCategory("release", "שחרור והסרה", "שחרור Device Owner והסרת מגן", Icons.Outlined.Settings),
        )
    }
    BackHandler(enabled = selected != null) { selected = null }

    val english = isEnglishUi()
    val current = categories.firstOrNull { it.id == selected }
    if (current == null) {
        Column(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp)) {
                Text("הגדרות", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Spacer(Modifier.size(10.dp))
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors(),
                    leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                    placeholder = { Text("חיפוש בהגדרות") },
                )
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(start = 16.dp, end = 16.dp, bottom = 20.dp),
            ) {
                val q = query.trim()
                if (q.isBlank()) {
                    items(categories, key = { it.id }) { item -> SettingsCategoryRow(item) { selected = item.id } }
                } else {
                    // Match both the Hebrew source text and what is shown in the current language.
                    fun hit(vararg t: String) = t.any { it.contains(q, true) || tr(it, english).contains(q, true) }
                    val byEntry = ENTRIES.filter { hit(it.title, it.summary) }
                    val byCat = categories.filter { hit(it.title, it.summary) }
                    items(byCat, key = { "c-" + it.id }) { item -> SettingsCategoryRow(item) { selected = item.id } }
                    items(byEntry, key = { "e-" + it.category + it.title }) { e ->
                        val cat = categories.first { it.id == e.category }
                        SettingsResultRow(e.title, cat.title, cat.icon) { selected = cat.id }
                    }
                    if (byCat.isEmpty() && byEntry.isEmpty()) item { Text("לא נמצאו הגדרות מתאימות.", Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant) }
                }
            }
        }
    } else {
        SettingsCategoryPage(
            category = current,
            onBack = { selected = null },
            onChangePin = onChangePin,
            onRecovery = onRecovery,
            onOpenHome = onOpenHome,
            onOpenProtection = onOpenProtection,
            onNavigate = onNavigate,
        )
    }
}

@Composable
private fun SettingsResultRow(title: String, where: String, icon: ImageVector, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(where, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
}

@Composable
private fun SettingsCategoryRow(item: SettingsCategory, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 8.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier.size(42.dp),
            shape = RoundedCornerShape(14.dp),
            color = MaterialTheme.colorScheme.secondaryContainer,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(item.icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSecondaryContainer)
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(item.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            Text(item.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
}

@Composable
private fun SettingsCategoryPage(
    category: SettingsCategory,
    onBack: () -> Unit,
    onChangePin: () -> Unit,
    onRecovery: () -> Unit,
    onOpenHome: () -> Unit,
    onOpenProtection: () -> Unit,
    onNavigate: (String) -> Unit,
) {
    val ctx = LocalContext.current
    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 8.dp, end = 16.dp, top = 4.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            androidx.compose.material3.IconButton(onClick = onBack) {
                androidx.compose.material3.Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "חזרה להגדרות")
            }
            Text(category.title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
            when (category.id) {
                // These pages bring their own scrolling and fill the space, so they are not placed inside the list below.
                "release" -> MoreTab(
                    releaseOnly = true,
                    onChangePin = onChangePin,
                    onRecovery = onRecovery,
                    onOpenHome = onOpenHome,
                    onOpenProtection = onOpenProtection,
                    onNavigate = onNavigate,
                )
                "backup" -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 4.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("גיבוי מקומי של הגדרות מגן, ללא קודי סוד, מונים או חלונות זמן פעילים.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    BackupPage()
                }
                else -> androidx.compose.foundation.lazy.LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    item {
                        when (category.id) {
                            "notifications" -> NotificationsSettings()
                            "appearance" -> AppearanceSettings()
                            "security" -> SecuritySettings(ctx, onChangePin, onRecovery)
                            "privacy" -> PrivacySettings()
                            "about" -> AboutSettings(ctx)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SettingsGroup(title: String, content: @Composable () -> Unit) {
    FlatSection(title) { content() }
}

/** A read-only line: explains how something works, without pretending to be a control. */
@Composable
private fun SettingsInfo(title: String, summary: String? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun SettingsAction(title: String, summary: String? = null, action: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = action).padding(vertical = 10.dp)) {
        Text(title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        if (summary != null) Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
private fun NotificationsSettings() {
    val context = LocalContext.current
    SettingsGroup("אילו אירועים יוצגו כהתראה") {
        Text("התראה במכשיר כשמשהו קורה בהגנה", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf("כבוי", "קריטיים בלבד", "חשובים", "הכול").forEachIndexed { i, label ->
                androidx.compose.material3.FilterChip(selected = ExtrasStore.notifyLevel == i, onClick = { ExtrasStore.setNotifyLevel(i) }, label = { Text(label) })
            }
        }
        Text(
            when (ExtrasStore.notifyLevel) {
                0 -> "לא תתקבל התראה. האירועים ימשיכו להישמר בלשונית ההתראות."
                1 -> "רק כשההגנה נפגעת קשות, למשל שירות הנגישות כבה."
                2 -> "קריטיים וחשובים, כמו ניסיון הסרה או שינוי הגדרות הגנה."
                else -> "כל האירועים מלבד הודעות מידע."
            },
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ExtrasStore.commitmentActive()) Text("מצב מחויבות פעיל: אי אפשר להפחית את ההתראות.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
    SettingsGroup("צליל, רטט וחשיבות") {
        SettingsAction("הגדרות ערוץ אירועי הגנה", "צליל, רטט ותצוגה במסך הנעילה של התראות האירועים") { ExtrasRuntime.openChannelSettings(context) }
        HorizontalDivider()
        SettingsAction("הרשאת התראות ב־Android", "פתיחת הגדרות ההתראות של המכשיר") {
            runCatching { context.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)) }
        }
    }
    SettingsGroup("יומן האירועים") {
        Text("כמה זמן לשמור אירועים שנפתרו", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 8.dp)) {
            listOf<Pair<Int?, String>>(null to "ללא הגבלה", 30 to "30 יום", 90 to "90 יום", 365 to "שנה").forEach { (days, label) ->
                androidx.compose.material3.FilterChip(selected = EventLog.retentionDays == days, onClick = { EventLog.setRetention(days) }, label = { Text(label) })
            }
        }
        Text("אירועים פתוחים נשמרים תמיד, בלי קשר להגדרה.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        HorizontalDivider(Modifier.padding(top = 8.dp))
        SettingsAction("סמן את כל האירועים כנקראו", null) { EventLog.markAllRead() }
    }
    SettingsGroup("התראות לאדם נוסף") {
        SettingsAction("שותף אחריות", "הודעת SMS לשותף כשההגנה משתנה, ודוחות") { Session.route = "tools" }
    }
}

@Composable
private fun AppearanceSettings() {
    val context = LocalContext.current
    val theme = SpecUiPreferences.themeMode
    SettingsGroup("ערכת נושא") {
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("בהיר", "כהה", "לפי המכשיר").forEachIndexed { i, label ->
                androidx.compose.material3.FilterChip(
                    selected = theme == i,
                    onClick = { SpecUiPreferences.setThemeMode(context, i) },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
    Spacer(Modifier.size(10.dp))
    SettingsGroup("צבע האפליקציה") {
        @OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
        androidx.compose.foundation.layout.FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            ACCENTS.forEachIndexed { i, a ->
                val chosen = ExtrasStore.accent == i
                Box(
                    Modifier.size(44.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(a.light)
                        .clickable { ExtrasStore.setAccent(i) },
                    contentAlignment = Alignment.Center,
                ) { if (chosen) Icon(androidx.compose.material.icons.Icons.Filled.Check, a.he, tint = androidx.compose.ui.graphics.Color.White) }
            }
            if (android.os.Build.VERSION.SDK_INT >= 31) {
                Box(
                    Modifier.size(44.dp)
                        .clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Brush.sweepGradient(listOf(Color(0xFF4285F4), Color(0xFF34A853), Color(0xFFFBBC04), Color(0xFFEA4335), Color(0xFF4285F4))))
                        .clickable { ExtrasStore.setAccent(DYNAMIC_ACCENT) },
                    contentAlignment = Alignment.Center,
                ) { if (ExtrasStore.accent == DYNAMIC_ACCENT) Icon(androidx.compose.material.icons.Icons.Filled.Check, "Material You", tint = Color.White) }
            }
        }
        Text(if (ExtrasStore.accent == DYNAMIC_ACCENT) "לפי הטפט (Material You)" else ACCENTS[ExtrasStore.accent.coerceIn(0, ACCENTS.lastIndex)].he, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Spacer(Modifier.size(10.dp))
    SettingsGroup("שפה וכיוון") {
        Column(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Column {
                Text("שפת האפליקציה", fontWeight = FontWeight.Medium)
                Text("החלפה מיידית בין עברית לאנגלית", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            LanguagePicker()
        }
    }
    Spacer(Modifier.size(10.dp))
    SettingsGroup("תנועה וניווט") {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("הפעלת אנימציות", fontWeight = FontWeight.Medium)
                Text("מכבד גם את הגדרות הפחתת התנועה של Android", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(
                checked = SpecUiPreferences.animationsEnabled,
                onCheckedChange = { SpecUiPreferences.setAnimationsEnabled(context, it) },
            )
        }
        Text("מיקום הניווט", fontWeight = FontWeight.Medium, modifier = Modifier.padding(top = 8.dp))
        Row(Modifier.fillMaxWidth().padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("סרגל תחתון" to 1, "סרגל עליון" to 2, "תפריט צד" to 0).forEach { (label, mode) ->
                androidx.compose.material3.FilterChip(
                    selected = SpecUiPreferences.navigationMode == mode,
                    onClick = { SpecUiPreferences.setNavigationMode(context, mode) },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
    }
}

@Composable
private fun SecuritySettings(ctx: Context, onChangePin: () -> Unit, onRecovery: () -> Unit) {
    SettingsGroup("קוד כניסה") {
        SettingsAction("שינוי קוד PIN", "יידרש אימות של הקוד הנוכחי") { onChangePin() }
        HorizontalDivider()
        SettingsAction(if (Store.hasRecovery) "חידוש קוד שחזור" else "יצירת קוד שחזור", "קוד חד־פעמי למקרה ששוכחים את הקוד הראשי") { onRecovery() }
    }
    Spacer(Modifier.size(10.dp))
    SettingsGroup("כניסה ביומטרית") {
        if (Bio.available(ctx)) {
            var enabled by rememberSaveable { mutableStateOf(Store.biometric) }
            Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("זיהוי ביומטרי", fontWeight = FontWeight.Medium)
                    Text("פתיחה באמצעות מנגנון הזיהוי של המכשיר", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = enabled, onCheckedChange = { checked ->
                    if (!checked) { Store.setBiometric(false); enabled = false }
                    else {
                        val activity = Bio.activity(ctx)
                        if (activity != null) Bio.prompt(activity, ctx.getString(R.string.bio_prompt_title), ctx.getString(R.string.cancel)) {
                            Store.setBiometric(true); enabled = true
                        }
                    }
                })
            }
        } else {
            Text("זיהוי ביומטרי אינו זמין במכשיר זה.", Modifier.padding(vertical = 10.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    Spacer(Modifier.size(10.dp))
    SettingsGroup("הגנה מפני ניסיונות שגויים") {
        val max = ExtrasStore.maxAttempts
        Text("כמה קודים שגויים מותרים לפני שהמקלדת ננעלת", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(3 to "3 ניסיונות", 5 to "5 (ברירת מחדל)", 10 to "10 ניסיונות").forEach { (n, label) ->
                androidx.compose.material3.FilterChip(
                    selected = max == n,
                    onClick = { ExtrasStore.setMaxAttempts(n) },
                    label = { Text(label, maxLines = 1) },
                    modifier = Modifier.weight(1f),
                )
            }
        }
        Text(
            "אחרי המספר שבחרת המקלדת ננעלת ל־30 שניות, וכל ניסיון שגוי נוסף מכפיל את ההשהיה עד 15 דקות. ההשהיה נמדדת בשעון שאי אפשר להזיז.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (ExtrasStore.commitmentActive()) Text("מצב מחויבות פעיל: אי אפשר להגדיל את מספר הניסיונות.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun InfoRow(title: String, summary: String, body: String) {
    var show by remember { mutableStateOf(false) }
    SettingsAction(title, summary) { show = true }
    if (show) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { show = false },
            title = { Text(title) },
            text = { Text(body) },
            confirmButton = { TextButton(onClick = { show = false }) { Text("הבנתי") } },
        )
    }
}

@Composable
private fun PrivacySettings() {
    var confirmClear by remember { mutableStateOf(false) }
    SettingsGroup("פרטיות המסך") {
        Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("הסתרת מגן מצילומי מסך", fontWeight = FontWeight.Medium)
                Text("מגן לא תופיע בצילומי מסך ובתצוגת האפליקציות האחרונות.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Switch(checked = ExtrasStore.secureScreen, onCheckedChange = { ExtrasStore.setSecureScreen(it) })
        }
    }
    SettingsGroup("הנתונים שלך") {
        InfoRow(
            "איפה הנתונים נשמרים", "רק במכשיר הזה",
            "ההגדרות, הכללים ויומן האירועים נשמרים באחסון הפרטי של מגן במכשיר. אפליקציות אחרות לא יכולות לקרוא אותם. קוד הכניסה נשמר רק כחתימה מוצפנת, ולא ניתן לשחזר ממנו את הקוד.",
        )
        HorizontalDivider()
        InfoRow(
            "מה יוצא מהמכשיר", "כמעט כלום",
            "מגן לא שולחת נתונים לשום שרת. הרשת משמשת רק לבדיקת עדכונים והורדתם מ־GitHub, ולא נשלח אליה מידע על המכשיר או על השימוש. הודעות SMS לשותף אחריות נשלחות רק אם הפעלת זאת בעצמך.",
        )
        HorizontalDivider()
        InfoRow(
            "שיתוף דוחות", "מה רואים לפני השיתוף",
            "לפני שיתוף דוח אירועים מוצג תוכן הדוח המלא, והוא נשלח רק אחרי אישורך. אין בדוח קוד כניסה, קוד שחזור או נתוני אימות. בדוק בכל זאת שאין בו מידע אישי שאינך רוצה לחשוף.",
        )
        HorizontalDivider()
        SettingsAction("גיבוי ושחזור", "גיבוי מקומי של ההגדרות, בלי קודים סודיים") { Session.settingsTarget = "backup" }
        HorizontalDivider()
        SettingsAction("מחיקת יומן האירועים", "מוחק את כל ההיסטוריה המקומית של האירועים") { confirmClear = true }
    }
    if (confirmClear) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("מחיקת יומן האירועים?") },
            text = { Text("כל האירועים וההיסטוריה המקומית יימחקו. לא ניתן לבטל פעולה זו.") },
            confirmButton = { TextButton(onClick = { EventLog.clearAll(); confirmClear = false }) { Text("מחיקה", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("ביטול") } },
        )
    }
}

@Composable
private fun AboutSettings(ctx: Context) {
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "—" }.getOrDefault("—")
    }
    SettingsGroup("פרטי האפליקציה") {
        SettingsAction("מגן", "גרסה $version") {}
        HorizontalDivider()
        val st = Updater.state
        val sub = when (st) {
            is Updater.State.Idle -> stringResource(R.string.update_hint)
            is Updater.State.Checking -> stringResource(R.string.update_checking)
            is Updater.State.UpToDate -> stringResource(R.string.update_up_to_date)
            is Updater.State.Available -> stringResource(R.string.update_available, st.code)
            is Updater.State.Downloading -> stringResource(R.string.update_downloading, st.percent)
            is Updater.State.Verifying -> stringResource(R.string.update_verifying)
            is Updater.State.Ready -> stringResource(R.string.update_ready)
            is Updater.State.Failed -> stringResource(st.message) + (st.detail?.let { " ($it)" } ?: "")
        }
        SettingsAction(stringResource(R.string.update_title), sub) {
            when (st) {
                is Updater.State.Available -> Updater.download(ctx)
                is Updater.State.Ready -> Updater.install(ctx)
                else -> Updater.check(ctx)
            }
        }
        HorizontalDivider()
        SettingsAction("מדריכים", "הסברים קצרים לפי נושא: הגנה, מכסות, זמנים, כלים ועוד") { openGuide() }
        HorizontalDivider()
        SettingsGroupSwitch()
        HorizontalDivider()
        SettingsAction("הערשלה", "פרופיל המפתח במתמחים טופ") {
            runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://mitmachim.top/user/%D7%94%D7%A2%D7%A8%D7%A9%D7%9C%D7%94"))) }
        }
    }
}


/** The optional community module: off until switched on, and then it adds the Shabbat and holiday page. */
@Composable
private fun SettingsGroupSwitch() {
    val on = app.magen.lock.ExtrasStore.communityModule
    Row(Modifier.fillMaxWidth().padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("התאמות לקהילה", fontWeight = FontWeight.Medium)
            Text("מוסיף חסימה בשבתות ובחגים לפי הלוח העברי וזמני השקיעה, בלשונית הזמנים.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = on, onCheckedChange = { app.magen.lock.ExtrasStore.setCommunityModule(it) })
    }
}
