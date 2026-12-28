package app.magen.lock.ui

import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Surface
import androidx.compose.runtime.remember
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.BorderStroke
import app.magen.lock.R
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.IconButton
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Storefront
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import kotlinx.coroutines.launch
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import app.magen.lock.AppSuspender
import app.magen.lock.Catalog
import app.magen.lock.GuardService
import app.magen.lock.OcrSettings
import app.magen.lock.ScreenRuleStore
import app.magen.lock.Policy
import app.magen.lock.SettingsCat
import app.magen.lock.Store
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import android.content.Context
import android.provider.Settings
import androidx.compose.ui.platform.LocalContext
private val gap = 12.dp

/** Presentation preference; enforcement settings are deliberately kept elsewhere. */
object SpecUiPreferences {
    var navigationMode by mutableIntStateOf(1) // 0 = overlay drawer, 1 = bottom, 2 = top
    var animationsEnabled by mutableStateOf(true)
    var themeMode by mutableIntStateOf(2) // 0 = light, 1 = dark, 2 = follow system

    fun load(context: Context) {
        val prefs = context.getSharedPreferences("magen_ui", Context.MODE_PRIVATE)
        navigationMode = prefs.getInt("navigationMode", 1).coerceIn(0, 2)
        animationsEnabled = prefs.getBoolean("animationsEnabled", true)
        themeMode = prefs.getInt("themeMode", 2).coerceIn(0, 2)
    }

    fun setNavigationMode(context: Context, mode: Int) {
        navigationMode = mode.coerceIn(0, 2)
        context.getSharedPreferences("magen_ui", Context.MODE_PRIVATE).edit().putInt("navigationMode", navigationMode).apply()
    }

    fun setAnimationsEnabled(context: Context, enabled: Boolean) {
        animationsEnabled = enabled
        context.getSharedPreferences("magen_ui", Context.MODE_PRIVATE).edit().putBoolean("animationsEnabled", enabled).apply()
    }

    fun setThemeMode(context: Context, mode: Int) {
        themeMode = mode.coerceIn(0, 2)
        context.getSharedPreferences("magen_ui", Context.MODE_PRIVATE).edit().putInt("themeMode", themeMode).apply()
    }

    fun shouldAnimate(context: Context): Boolean {
        if (!animationsEnabled) return false
        return runCatching {
            val resolver = context.contentResolver
            Settings.Global.getFloat(resolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f &&
                Settings.Global.getFloat(resolver, Settings.Global.TRANSITION_ANIMATION_SCALE, 1f) > 0f
        }.getOrDefault(true)
    }
}

@Composable
private fun SpecPage(title: String, subtitle: String? = null, preview: Boolean = true, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
        if (preview) Text("תצוגה מקדימה: חלק מהאפשרויות עדיין אינן מחוברות למנגנון האכיפה.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
    }
}
@Composable
private fun SpecCard(title: String, description: String? = null, content: @Composable () -> Unit = {}) {
    FlatSection(title, description) { content() }
}
@Composable
private fun SpecToggle(title: String, detail: String? = null, initial: Boolean = false) {
    var checked by rememberSaveable(title) { mutableStateOf(initial) }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title)
            if (detail != null) Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Switch(checked = checked, onCheckedChange = { checked = it })
    }
}
@Composable
private fun SpecField(label: String, initial: String = "") {
    var value by rememberSaveable(label) { mutableStateOf(initial) }
    OutlinedTextField(value = value, onValueChange = { value = it }, label = { Text(label) }, singleLine = true, modifier = Modifier.fillMaxWidth())
}

@Composable
fun BlockingsHub(onExit: (() -> Unit)? = null) {
    var selected by rememberSaveable { mutableIntStateOf(-1) }
    var customPage by rememberSaveable { mutableIntStateOf(-1) }
    val seenNav = remember { NavReset.tick }
    androidx.compose.runtime.LaunchedEffect(NavReset.tick) { if (NavReset.tick != seenNav) { selected = -1; customPage = -1 } }
    androidx.compose.runtime.LaunchedEffect(Session.blockingsTarget) {
        Session.blockingsTarget?.let { selected = it; Session.blockingsTarget = null }
    }
    val labels = listOf("חסימת אפליקציות", "חסימת חלקי הגדרות", "חסימות נוספות", "חסימת התקנות")
    val icons = listOf(Icons.Filled.Apps, Icons.Filled.Settings, Icons.Filled.Security, Icons.Filled.Storefront)
    val summaries = listOf("בחירת האפליקציות שייחסמו, ובאיזה אופן", "חסימת מסכי מערכת כמו Wi-Fi, VPN והרשאות", "חסימה לפי טקסט, ו־VideoStop לנגני וידאו", "חנות Google Play וקובצי APK")
    val goBack: () -> Unit = { if (selected == 2 && customPage >= 0) customPage = -1 else selected = -1 }
    BackHandler(enabled = selected >= 0 || onExit != null, onBack = { if (selected >= 0) goBack() else onExit?.invoke() })
    if (selected >= 0) {
        Column(Modifier.fillMaxSize()) {
            BackBar(
                onBack = goBack,
                title = if (selected == 2 && customPage >= 0) CUSTOM_PAGES[customPage.coerceIn(0, 1)] else labels[selected.coerceIn(0, 3)],
                tag = "blocking_back",
                description = "חזרה",
            )
            Box(Modifier.weight(1f)) {
                when (selected) {
                    0 -> AppsTab()
                    1 -> SystemComponentsScreen(onOpenTextRules = { selected = 2; customPage = 0 })
                    3 -> InstallBlocksScreen()
                    else -> CustomRulesScreen(customPage) { customPage = it }
                }
            }
        }
    } else {
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (onExit != null) BackBar(onBack = onExit, title = "חסימות כלליות וכלים נוספים", tag = "legacy_back", description = "חזרה") else PageTitle("חסימות")
            fun summary(n: Int, one: String): String = if (n == 0) "לא מוגדר" else "$n $one"
            val counts = listOf(
                summary(app.magen.lock.Store.locked.size, "אפליקציות"),
                summary(app.magen.lock.Store.blockedSettings.size, "חלקים חסומים"),
                summary(app.magen.lock.Store.customKeywords.size, "מילות מפתח"),
                listOf(app.magen.lock.Store.blockPlay, app.magen.lock.Store.blockApk).count { it }.let { if (it == 0) "כבויה" else "$it מתוך 2 פעילות" },
            )
            val on = listOf(
                app.magen.lock.Store.locked.isNotEmpty(), app.magen.lock.Store.blockedSettings.isNotEmpty(),
                app.magen.lock.Store.customKeywords.isNotEmpty(), app.magen.lock.Store.blockPlay || app.magen.lock.Store.blockApk,
            )
            TileGrid {
                labels.forEachIndexed { i, label ->
                    tile { m ->
                        ActionTile(icons[i], label, counts[i], m.testTag("blocking_tab_$i"), active = on[i]) { selected = i }
                    }
                }
            }
            GuideLink("blocking", "מדריך: חסימת אפליקציות והגדרות")
        }
    }
}

@Composable
fun TimesHub() {
    var selected by rememberSaveable { mutableIntStateOf(0) }
    val seenNav = remember { NavReset.tick }
    androidx.compose.runtime.LaunchedEffect(NavReset.tick) { if (NavReset.tick != seenNav) selected = 0 }
    val labels = if (app.magen.lock.ExtrasStore.communityModule) listOf("כל המכשיר", "קבוצות", "שבת וחגים") else listOf("כל המכשיר", "קבוצות")
    Column(Modifier.fillMaxSize()) {
        PageTitle("זמנים", Modifier.padding(horizontal = 16.dp))
        SegmentedTabs(labels, selected, { selected = it }, "times_tab_", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        Box(Modifier.weight(1f)) {
            when (selected) {
                0 -> WholeDeviceScheduleScreen()
                1 -> GroupsManagementScreen()
                else -> ShabbatScreen()
            }
        }
    }
}

/** A single pill-shaped control with the chosen segment filled; replaces rows of identical buttons. */
@Composable
internal fun SegmentedTabs(labels: List<String>, selected: Int, onSelect: (Int) -> Unit, tagPrefix: String, modifier: Modifier = Modifier) {
    Surface(modifier.fillMaxWidth(), shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f)) {
        Row(Modifier.padding(4.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            labels.forEachIndexed { i, label ->
                val on = i == selected
                Surface(
                    onClick = { onSelect(i) },
                    modifier = Modifier.weight(1f).testTag("$tagPrefix$i"),
                    shape = RoundedCornerShape(50),
                    color = if (on) MaterialTheme.colorScheme.surface else Color.Transparent,
                    shadowElevation = if (on) 1.dp else 0.dp,
                ) {
                    Text(
                        label,
                        Modifier.padding(vertical = 10.dp),
                        textAlign = TextAlign.Center,
                        maxLines = 1,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = if (on) FontWeight.Bold else FontWeight.Normal,
                        color = if (on) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun WholeDeviceScheduleScreen() {
    SpecPage("לוח זמנים לכל המכשיר", "זמני חסימה שחלים על כל האפליקציות המנוהלות, בנוסף ללוח הזמנים של כל אפליקציה. אפליקציות חיוניות לא נחסמות.", preview = false) { GuideLink("schedules", "מדריך: לוחות זמנים"); DeviceScheduleEditor() }
}

@Composable
private fun GroupsManagementScreen() {
    SpecPage("מכסות משותפות", "קבוצת אפליקציות שחולקת מכסה יומית אחת.", preview = false) { GuideLink("quotas", "מדריך: מכסות זמן"); GroupsRules() }
}

@Composable
private fun QuotasScreen() {
    SpecPage("מכסות שימוש", "בחר אפליקציה כדי להגדיר מכסה יומית. השימוש נספר רק כשהאפליקציה בחזית ומתאפס בחצות המקומית.", preview = false) { GuideLink("quotas", "מדריך: מכסות זמן"); AppsRules() }
}
@Composable
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
private fun SchedulesScreen() {
    SpecPage("לוחות זמנים", "בחר אפליקציה כדי להגדיר זמני חסימה שבועיים, מעבר חצות וחריגים לפי תאריך.", preview = false) { GuideLink("schedules", "מדריך: לוחות זמנים"); AppsRules() }
}
@Composable
private fun ShabbatScreen() {
    SpecPage("חסימה בשבתות ובחגים יהודיים", "חסימת האפליקציות המנוהלות בשבת ובימים טובים. חול המועד אינו נחסם.", preview = false) { ShabbatRules() }
}
@Composable
private fun SystemComponentsScreen(onOpenTextRules: () -> Unit = {}) {
    var query by rememberSaveable { mutableStateOf("") }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    val childrenOf = Catalog.children
    val groups = Catalog.settings.filter { it.parent == null }.groupBy { it.group }
    val selected = Catalog.settings.firstOrNull { it.id == selectedId }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("חסימת חלקי הגדרות", style = MaterialTheme.typography.titleLarge)
        Text("בחר קטגוריה כדי לפתוח את תתי־ההגדרות שלה. הפעלת חסימה בקטגוריה תחסום רק את המסך המרכזי שלה.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        OutlinedTextField(
            value = query, onValueChange = { query = it }, placeholder = { Text("חיפוש בהגדרות") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
        )
        Surface(shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.5f)) {
            Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(stringResource(R.string.settings_not_found_hint), style = MaterialTheme.typography.bodyMedium)
                Text(stringResource(R.string.settings_availability_note), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = onOpenTextRules) { Text(stringResource(R.string.settings_open_text_rules)) }
            }
        }
        if (query.isNotBlank()) {
            // A search looks through every page, including sub-settings, and lists the matches directly.
            val matches = Catalog.settings.filter { cat ->
                val label = stringResource(cat.title)
                label.contains(query, true) || cat.id.contains(query, true) || cat.keywords.any { it.contains(query, true) }
            }
            SpecCard(stringResource(R.string.search_results, matches.size)) {
                if (matches.isEmpty()) Text("לא נמצאו הגדרות מתאימות.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                matches.forEach { cat ->
                    val parent = cat.parent?.let { Catalog.byId[it] }
                    SwitchListRow(
                        title = stringResource(cat.title),
                        checked = cat.id in Store.blockedSettings,
                        onChange = { Store.setBlockedSetting(cat.id, it) },
                        supporting = if (parent != null) stringResource(R.string.search_in, stringResource(parent.title)) else enforcementLevel(cat, Policy.isOwner(LocalContext.current)),
                        icon = cat.icon,
                    )
                }
            }
        } else groups.forEach { (group, categories) ->
            SpecCard(stringResource(group.title)) {
                categories.forEach { cat ->
                    val label = stringResource(cat.title)
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(cat.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f)) {
                            Text(label, fontWeight = FontWeight.Medium)
                            Text(enforcementLevel(cat, Policy.isOwner(LocalContext.current)),
                                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        Switch(checked = cat.id in Store.blockedSettings, onCheckedChange = { Store.setBlockedSetting(cat.id, it) })
                        if (childrenOf[cat.id].orEmpty().isNotEmpty()) {
                            IconButton(onClick = { selectedId = cat.id }) {
                                Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, contentDescription = stringResource(R.string.open_sub_settings))
                            }
                        }
                    }
                    RowDivider()
                }
            }
        }
        SpecCard("איך למצוא חלק מסוים בהגדרות?") {
            Text("פתח את אפליקציית ההגדרות במכשיר, נווט למסך המבוקש וחזור למגן. אפשר גם לחפש לפי שם ההגדרה או מילת מפתח.")
            Text("במכשירים נתמכים אפשר להפעיל את כלי הבחירה מתוך שירות הנגישות כדי לזהות את המסך הפתוח.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
    if (selected != null) {
        val label = stringResource(selected.title)
        AlertDialog(
            onDismissRequest = { selectedId = null },
            title = { Text(label) },
            text = {
                Column(
                    modifier = Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    val kids = childrenOf[selected.id].orEmpty()
                    if (kids.isNotEmpty()) {
                        Text("תתי־הגדרות", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text(stringResource(R.string.settings_availability_note),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        kids.forEach { child ->
                            SwitchListRow(
                                title = stringResource(child.title),
                                checked = child.id in Store.blockedSettings,
                                onChange = { Store.setBlockedSetting(child.id, it) },
                                supporting = stringResource(if (child.deviceSpecific) R.string.settings_device_specific else R.string.settings_sub_separate),
                                icon = child.icon,
                            )
                        }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { selectedId = null }) { Text("סיום") } },
        )
    }
}

private val CUSTOM_PAGES = listOf("חסימה לפי מילות מפתח", "VideoStop")

/** Extra blocking rules: a short list of tiles, each opening its own page. */
@Composable
private fun CustomRulesScreen(page: Int, onOpen: (Int) -> Unit) {
    when (page) {
        0 -> KeywordRulesPage()
        1 -> SpecPage("VideoStop", "זיהוי מסכי וידאו ונגנים באפליקציות ובדפדפן.") { VideoStopEditor() }
        else -> Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            TileGrid {
                tile { m ->
                    ActionTile(Icons.Filled.Search, CUSTOM_PAGES[0], "${Store.customKeywords.size}", m.testTag("custom_tab_0"), active = Store.customKeywords.isNotEmpty()) { onOpen(0) }
                }
                tile { m ->
                    ActionTile(Icons.Filled.PlayCircle, CUSTOM_PAGES[1], null, m.testTag("custom_tab_1")) { onOpen(1) }
                }
            }
        }
    }
}

@Composable
private fun KeywordRulesPage() {
    var keyword by rememberSaveable { mutableStateOf("") }
    SpecPage("חסימה לפי מילות מפתח", "מסך שבכותרתו מופיעה אחת המילים האלה ייסגר (גם כחלק מכותרת ארוכה יותר). כדאי להשתמש במילה ממוקדת, כדי לא לחסום מסכים שאינם קשורים.") {
        SpecCard("הוספת מילה") {
            TextBox("מילת מפתח או כותרת מסך", keyword, { keyword = it }, Modifier.fillMaxWidth())
            if (keyword.isNotBlank() && app.magen.lock.core.KeywordMatch.isShort(keyword)) {
                Text("המילה קצרה מ-3 תווים, ולכן היא תחסום רק מסך שכל הכותרת שלו זהה לה.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            Button(onClick = { Store.addKeyword(keyword); keyword = "" }, enabled = keyword.isNotBlank()) { Text("הוספה") }
        }
        if (Store.customKeywords.isNotEmpty()) SpecCard("המילות שלך") {
            Store.customKeywords.forEach { item ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(item, Modifier.weight(1f))
                    TextButton(onClick = { Store.removeKeyword(item) }) { Text("הסרה") }
                }
            }
        }
    }
}

@Composable
fun NotificationsCenterScreen(onOpenSettings: () -> Unit = {}) {
    EventLogPanel(
        title = "התראות",
        subtitle = "",
        showProtectionStatus = true,
        onOpenSettings = onOpenSettings,
    )
}

@Composable
fun SpecRouteScreen(route: String, onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    Column(Modifier.fillMaxSize().statusBarsPadding()) {
        if (route != "tools") BackBar(onBack = onBack)
        Box(Modifier.weight(1f)) {
            when (route) { "log" -> SecurityLogScreen(); "backup" -> BackupScreen(); "rules" -> RulesScreen(onClose = onBack); "safety" -> SafetyScreen(); "screenrules" -> ScreenRulesScreen(); "tools" -> ToolsHub(onExit = onBack); else -> AppSettingsScreen() }
        }
    }
}
/**
 * Safety and enforcement diagnostics. Every line comes from a real reading (Policy.diagnose and Policy.lastReport).
 * A reading that failed or is missing is shown as unknown, and success is shown only when everything checked is fine.
 * The only button re-runs the real enforcement check; there is no release button here.
 */
@Composable
private fun SafetyScreen() {
    val context = LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var tick by rememberSaveable { mutableIntStateOf(0) }
    var busy by rememberSaveable { mutableStateOf(false) }
    // Policy.lastApplyError is Compose state, so the screen also refreshes by itself when an apply fails.
    val applyErr = Policy.lastApplyError
    // Take a fresh reading when the screen opens, so it never shows what was true some time ago.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        busy = true
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            Policy.apply()
            AppSuspender.sync(context, accessibilityRunning = Policy.accessibilityOn(context), force = true)
        }
        tick++
        busy = false
    }
    val items = androidx.compose.runtime.remember(tick, applyErr) {
        app.magen.lock.core.SafetyDiagnostics.build(Policy.diagnose(context))
    }
    SpecPage("אבחון בטיחות ואכיפה", "מצב ההגנה כפי שנקרא עכשיו מאנדרואיד. מידע שלא ניתן לקרוא מוצג כלא ידוע, ולא כהצלחה.", preview = false) {
        val ok = app.magen.lock.core.SafetyDiagnostics.allOk(items)
        SpecCard(
            if (ok) "הכל תקין" else "לא הכל אומת",
            if (ok) "כל הבדיקות שבוצעו עברו."
            else "לפחות בדיקה אחת נכשלה, חלקית או לא ידועה. אין להסיק מכאן שההגנה פועלת במלואה.",
        )
        items.forEach { item ->
            val mark = when (item.level) {
                app.magen.lock.core.DiagLevel.OK -> "תקין"
                app.magen.lock.core.DiagLevel.WARN -> "שים לב"
                app.magen.lock.core.DiagLevel.BAD -> "בעיה"
                app.magen.lock.core.DiagLevel.UNKNOWN -> "לא ידוע"
            }
            SpecCard(item.title + ": " + mark, item.detail)
        }
        Button(
            enabled = !busy,
            onClick = {
                busy = true
                scope.launch(kotlinx.coroutines.Dispatchers.IO) {
                    Policy.apply()
                    AppSuspender.sync(context, accessibilityRunning = Policy.accessibilityOn(context), force = true)
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        tick++
                        busy = false
                    }
                }
            },
        ) { Text(if (busy) "בודק..." else "בדוק עכשיו") }
        Text(
            "הבדיקה מריצה מחדש את האכיפה בפועל ומשווה אותה למצב ש-Android מדווח. היא אינה משחררת Device Owner.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
@Composable
private fun ScreenRulesScreen() {
    val context = LocalContext.current
    val rules = ScreenRuleStore.rules
    val service = GuardService.instance
    val statuses = service?.screenGuard?.statuses ?: emptyMap()
    SpecPage(
        "חסימת מסכים ורכיבים",
        "חסימה של מסך או רכיב בתוך אפליקציה, בלי לחסום את שאר האפליקציה. הזיהוי נשען על מה שהאפליקציה חושפת לשירות הנגישות.",
        preview = false,
    ) {
        if (service == null) {
            SpecCard("שירות הנגישות כבוי", "בלעדיו הכללים אינם נאכפים. הפעל את מגן בהגדרות הנגישות.")
        }
        Button(
            enabled = service != null,
            onClick = {
                service?.armScreenCapture()
                android.widget.Toast.makeText(context, "פתח את האפליקציה והמסך הרצויים, ולחץ על הכפתור הצף", android.widget.Toast.LENGTH_LONG).show()
            },
        ) { Text("הוסף חסימה מתוך מסך") }
        OcrCard(service)
        if (rules.isEmpty()) SpecCard("אין כללים", "כללים נוצרים רק מתוך מסך אמיתי: מזהים יציבים נדרשים, ואפליקציה שאינה חושפת אותם לא תוצע לחסימה.")
        rules.forEach { r ->
            val st = statuses[r.id]
            val stateText = when {
                !r.enabled -> "כבוי"
                !r.verified -> "ממתין לאישור, אינו נאכף"
                service == null -> "לא ידוע: השירות כבוי"
                !Store.blockingEnabled -> "מושהה: החסימה כבויה כרגע"
                st == null -> "לא ידוע: טרם נבדק"
                else -> when (st.state) {
                    app.magen.lock.core.EnfState.DISABLED -> "כבוי"
                    app.magen.lock.core.EnfState.UNVERIFIED_RULE -> "ממתין לאישור, אינו נאכף"
                    app.magen.lock.core.EnfState.EXCLUDED -> "מוחרג (אפליקציה מוגנת)"
                    app.magen.lock.core.EnfState.NOT_DETECTED -> "המסך אינו מוצג כעת"
                    app.magen.lock.core.EnfState.DETECTED_UNCERTAIN -> "זוהה, לא ודאי: לא נחסם"
                    app.magen.lock.core.EnfState.NEEDS_REVALIDATION -> "נדרש אימות מחדש: לא נחסם"
                    app.magen.lock.core.EnfState.ENFORCED_VERIFIED -> "נאכף ואומת"
                    app.magen.lock.core.EnfState.ENFORCED_UNCERTAIN -> "נאכף, לא מאומת"
                    app.magen.lock.core.EnfState.FAILED -> "האכיפה נכשלה"
                }
            }
            val kind = if (r.kind == app.magen.lock.core.RuleKind.SCREEN) "מסך" else "רכיב"
            val visualText = if (r.signature.visual.isEmpty()) "" else " תנאי OCR: " + when {
                !OcrSettings.enabled -> "זיהוי הטקסט החזותי כבוי, הכלל אינו נאכף."
                st == null || service == null -> "לא ידוע."
                else -> when (st.visual) {
                    app.magen.lock.core.VisualOutcome.FOUND -> "הטקסט זוהה בביטחון."
                    app.magen.lock.core.VisualOutcome.UNCERTAIN -> "זיהוי לא ודאי: לא נחסם."
                    app.magen.lock.core.VisualOutcome.ABSENT -> "הטקסט לא נמצא."
                    app.magen.lock.core.VisualOutcome.STALE -> "הקריאה ישנה או של מסך אחר: לא נחסם."
                    app.magen.lock.core.VisualOutcome.UNAVAILABLE -> "אין קריאה שמישה: לא נחסם."
                    app.magen.lock.core.VisualOutcome.WAITING -> "ממתין לקריאה."
                    app.magen.lock.core.VisualOutcome.CONFIRMING -> "הטקסט נקרא; ממתין לרצף עקבי מפריימים שונים (עדיין לא נחסם)."
                    app.magen.lock.core.VisualOutcome.NOT_USED -> "לא בשימוש."
                    else -> "המבנה אינו תואם, לא נקרא."
                }
            }
            SpecCard("$kind: ${r.label}", "אפליקציה: ${r.pkg}. מצב: $stateText.$visualText" + (st?.detail?.takeIf { it.isNotBlank() && r.enabled && r.verified }?.let { " $it" } ?: ""))
            var editing by remember(r.id) { mutableStateOf(false) }
            var phrase by remember(r.id) { mutableStateOf(r.signature.visual.firstOrNull()?.text ?: "") }
            var video by remember(r.id) { mutableStateOf(r.signature.visual.firstOrNull()?.isSequence ?: false) }
            if (editing) {
                OutlinedTextField(value = phrase, onValueChange = { phrase = it }, label = { Text("טקסט שחייב להופיע על המסך (OCR)") }, singleLine = true)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    androidx.compose.material3.Checkbox(checked = video, onCheckedChange = { video = it })
                    Text("כתוביות / טקסט בתוך וידאו: דורש רצף של ${app.magen.lock.core.VisualAnchor.VIDEO_CONFIRMATIONS} קריאות עקביות מפריימים שונים", style = MaterialTheme.typography.bodySmall)
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        val list = if (phrase.isBlank()) emptyList() else listOf(app.magen.lock.core.VisualAnchor(phrase.trim(), app.magen.lock.core.VisualAnchor.DEFAULT_MIN_CONFIDENCE, if (video) app.magen.lock.core.VisualAnchor.VIDEO_CONFIRMATIONS else 1))
                        if (ScreenRuleStore.setVisual(r.id, list)) editing = false
                        else android.widget.Toast.makeText(context, "לא ניתן לשמור (נעול, טקסט קצר מדי, או כלל שאינו כלל מסך עם Activity)", android.widget.Toast.LENGTH_LONG).show()
                    }) { Text("שמור") }
                    OutlinedButton(onClick = { editing = false }) { Text("בטל") }
                }
                Text("הטקסט הוא תנאי נוסף למבנה המסך ואינו מחליף אותו. אחרי השמירה יש לאשר את הכלל מחדש.", style = MaterialTheme.typography.bodySmall)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!r.verified) OutlinedButton(onClick = {
                    if (!ScreenRuleStore.confirm(r.id)) android.widget.Toast.makeText(context, "לא ניתן לאשר: הכלל נעול או חלש מדי", android.widget.Toast.LENGTH_SHORT).show()
                }) { Text("אשר כלל") }
                if (r.kind == app.magen.lock.core.RuleKind.SCREEN && OcrSettings.supported) OutlinedButton(onClick = { editing = !editing }) { Text("טקסט OCR") }
                OutlinedButton(onClick = {
                    if (!ScreenRuleStore.setEnabled(r.id, !r.enabled)) {
                        android.widget.Toast.makeText(context, "השינוי נעול כעת", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text(if (r.enabled) "כבה" else "הפעל") }
                OutlinedButton(onClick = {
                    if (!ScreenRuleStore.remove(r.id)) {
                        android.widget.Toast.makeText(context, "השינוי נעול כעת", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }) { Text("מחק") }
            }
        }
        Text(
            "מגבלות: כיסוי על רכיב אינו הוכחה שהפעולה חסומה (קיצורי דרך והתראות עוקפים). אפליקציות עם ממשק גרפי מלא, WebView או רכיבים בלי מזהה לא ניתנות לחסימה אמינה. מגן, ה-Keeper והגדרות המערכת מוחרגים תמיד.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** The opt-in switch for reading the screen as a picture, and what the last reading was (counts only, never the text). */
@Composable
private fun OcrCard(service: GuardService?) {
    val context = LocalContext.current
    SpecCard("זיהוי טקסט חזותי (OCR)", "קורא טקסט שמופיע על המסך גם כשהוא אינו נחשף לשירות הנגישות, כתנאי נוסף בכלל מסך. כבוי כברירת מחדל.") {
        if (!OcrSettings.supported) {
            Text("דורש Android 11 ומעלה (צילום מסך דרך שירות הנגישות). במכשיר הזה OCR אינו זמין.")
            return@SpecCard
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("הפעל OCR", Modifier.weight(1f))
            Switch(checked = OcrSettings.enabled, onCheckedChange = {
                if (!OcrSettings.setEnabled(it)) android.widget.Toast.makeText(context, "השינוי נעול כעת", android.widget.Toast.LENGTH_SHORT).show()
            })
        }
        val info = service?.screenGuard?.reader?.info
        Text(
            when {
                !OcrSettings.enabled -> "כבוי: כללים עם תנאי OCR אינם נאכפים."
                service == null -> "לא ידוע: שירות הנגישות כבוי."
                info == null -> "מופעל. טרם נקרא מסך (קריאה מתבצעת רק במסך שמבנהו תואם כלל עם תנאי OCR)."
                else -> when (info.status) {
                    app.magen.lock.core.OcrStatus.OK -> "קריאה אחרונה: זוהו ${info.lines} שורות (${info.durationMs} ms)."
                    app.magen.lock.core.OcrStatus.BLANK_IMAGE -> "הקריאה האחרונה: תמונה ריקה או חסומה (חלון מוגן?). לא נחסם."
                    app.magen.lock.core.OcrStatus.NO_IMAGE -> "הקריאה האחרונה: לא ניתן היה לצלם (${info.detail}). לא נחסם."
                    app.magen.lock.core.OcrStatus.FAILED -> "הקריאה האחרונה נכשלה (${info.detail}). לא נחסם."
                }
            },
        )
        Text("העיבוד מקומי בלבד: תמונות וטקסט אינם נשמרים ואינם נשלחים. חלונות מוגנים (FLAG_SECURE) אינם ניתנים לצילום.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SecurityLogScreen() {
    EventLogPanel(
        title = "יומן אבטחה",
        subtitle = "תיעוד אירועי הגנה, שינויים, כשלים וניסיונות עקיפה.",
        showProtectionStatus = false,
    )
}
@Composable
private fun BackupScreen() {
    SpecPage("גיבוי ושחזור", "גיבוי מקומי של הגדרות מגן, ללא קודי סוד, מונים או חלונות זמן פעילים.", preview = false) { BackupPage() }
}
@Composable
private fun AppSettingsScreen() {
    val context = LocalContext.current
    SpecPage("הגדרות", "התאמת התצוגה, השפה והתנהגות האפליקציה.") {
        SpecCard("שפה") {
            var language by rememberSaveable { mutableStateOf(Lang.current()) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = language.startsWith("he"), onClick = { language = "he"; Lang.set("he") }, label = { Text("עברית") })
                FilterChip(selected = language.startsWith("en"), onClick = { language = "en"; Lang.set("en") }, label = { Text("English") })
                FilterChip(selected = language.isBlank(), onClick = { language = ""; Lang.set("") }, label = { Text("שפת המכשיר") })
            }
            Text("החלפת השפה משנה את שפת הממשק ואת כיוון הכתיבה.")
        }
        SpecCard("מראה") {
            val theme = SpecUiPreferences.themeMode
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("בהיר", "כהה", "לפי המכשיר").forEachIndexed { i, label ->
                    FilterChip(selected = theme == i, onClick = { SpecUiPreferences.setThemeMode(context, i) }, label = { Text(label) })
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("הפעלת אנימציות", Modifier.weight(1f))
                Switch(
                    checked = SpecUiPreferences.animationsEnabled,
                    onCheckedChange = { SpecUiPreferences.setAnimationsEnabled(context, it) },
                )
            }
            Text("בחירת ערכת הנושא מוחלת מיד ונשמרת גם לאחר הפעלה מחדש.")
        }
        SpecCard("ניווט") {
            listOf("תפריט צד", "סרגל תחתון", "סרגל עליון").forEachIndexed { i, label ->
                FilterChip(selected = SpecUiPreferences.navigationMode == i, onClick = { SpecUiPreferences.setNavigationMode(context, i) }, label = { Text(label) })
            }
            Text("בחירת מיקום הניווט משנה מיד את מבנה הניווט.")
        }
        SpecCard("אבחון") {
            val runtime = Runtime.getRuntime()
            val usedMb = (runtime.totalMemory() - runtime.freeMemory()) / (1024 * 1024)
            val totalMb = runtime.totalMemory() / (1024 * 1024)
            val pm = context.getSystemService(android.content.Context.POWER_SERVICE) as android.os.PowerManager
            fun yn(b: Boolean) = if (b) "כן" else "לא"
            Text("שירות הנגישות פעיל: ${yn(Policy.accessibilityOn(context))}")
            Text("מנהל מכשיר: ${yn(Policy.isAdmin(context))} · Device Owner: ${yn(Policy.isOwner(context))}")
            Text("מוחרג מחיסכון בסוללה: ${yn(pm.isIgnoringBatteryOptimizations(context.packageName))}")
            Text("זיכרון JVM בשימוש: $usedMb MB מתוך $totalMb MB")
            Text("Android ${android.os.Build.VERSION.RELEASE} · API ${android.os.Build.VERSION.SDK_INT} · ${android.os.Build.MANUFACTURER} ${android.os.Build.MODEL}")
            Text("הערכים נקראים ישירות מהמערכת ברגע פתיחת המסך.", style = MaterialTheme.typography.bodySmall)
        }
        SpecCard("התראות", "סימון אירועים כנקראו בעת פתיחת מסך היומן, לכל רמת חומרה.") {
            listOf(
                app.magen.lock.EventSeverity.CRITICAL to "קריטית",
                app.magen.lock.EventSeverity.HIGH to "גבוהה",
                app.magen.lock.EventSeverity.MEDIUM to "בינונית",
                app.magen.lock.EventSeverity.LOW to "נמוכה",
            ).forEach { (sev, label) ->
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("סמן כנקרא בפתיחה: $label", Modifier.weight(1f))
                    Switch(checked = sev in app.magen.lock.EventLog.markReadOnOpen, onCheckedChange = { app.magen.lock.EventLog.setMarkReadOnOpen(sev, it) })
                }
            }
        }
        SpecCard("פרטיות") {
            Text("לפני שיתוף דוח אירועים מוצג תוכן הדוח המלא ורק אחרי אישורך הוא נשלח. מגן פועלת מקומית ולא נדרש חשבון ענן או שירות בתשלום.")
        }
    }
}

/** How strongly a settings category is enforced right now: by Android itself (Device Owner) or only by screen blocking. */
private fun enforcementLevel(cat: SettingsCat, owner: Boolean): String = when {
    cat.restriction != null && owner -> "נאכף ברמת המערכת (מצב חזק) ובנוסף בחסימת מסך"
    cat.restriction != null -> "חסימת מסך דרך הנגישות; אכיפת מערכת זמינה רק במצב חזק"
    else -> "חסימת מסך דרך הנגישות בלבד"
}
