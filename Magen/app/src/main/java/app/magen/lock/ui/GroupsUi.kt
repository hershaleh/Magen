package app.magen.lock.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowLeft
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Wifi
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.magen.lock.AppsChanged
import app.magen.lock.BlockGroups
import app.magen.lock.BlockGroups.Group
import app.magen.lock.Catalog
import app.magen.lock.R
import app.magen.lock.core.CustomKeyword

private enum class GPage { LIST, TIMES, SETTINGS, APPS, SYSTEM, NET, MORE, DEV, KEYWORDS, VIDEO, TOOLS }

/** The Blockings tab: a list of named blocking groups. Everything else about blocking is reached through a group. */
@Composable
fun BlockingsTab() {
    var page by remember { mutableStateOf(GPage.LIST) }
    var draft by remember { mutableStateOf<Group?>(null) }
    var isNew by remember { mutableStateOf(false) }
    var dialog by remember { mutableStateOf(false) }
    val seen = remember { NavReset.tick }
    LaunchedEffect(NavReset.tick) {
        if (NavReset.tick != seen) { page = GPage.LIST; draft = null; dialog = false }
    }

    val g = draft
    if (g != null && page != GPage.LIST) {
        val back: () -> Unit = {
            page = when (page) { GPage.APPS, GPage.SYSTEM, GPage.NET, GPage.MORE, GPage.DEV -> GPage.SETTINGS; GPage.KEYWORDS, GPage.VIDEO, GPage.TOOLS -> GPage.MORE; else -> GPage.LIST }
            if (page == GPage.LIST) dialog = true
        }
        BackHandler(onBack = back)
        if (page == GPage.TOOLS) {
            ToolsHub(onExit = back)
            return
        }
        Column(Modifier.fillMaxSize()) {
            BackBar(
                onBack = back,
                title = when (page) {
                    GPage.TIMES -> "זמני פעולה"
                    GPage.SETTINGS -> "הגדרת החסימה"
                    GPage.APPS -> "חסימת אפליקציות"
                    GPage.SYSTEM -> "חסימת חלקי הגדרות"
                    GPage.NET -> "חסימות רשת"
                    GPage.MORE -> "חסימות נוספות"
                    GPage.DEV -> "בפיתוח"
                    GPage.VIDEO -> "VideoStop"
                    else -> "מילות מפתח"
                },
                tag = "group_back",
            )
            Box(Modifier.weight(1f)) {
                when (page) {
                    GPage.TIMES -> TimesPage(g, { draft = it }, onDone = back)
                    GPage.SETTINGS -> SettingsPage(g, { draft = it }, onOpen = { page = it })
                    GPage.APPS -> AppsCategory(g) { draft = it }
                    GPage.NET -> NetPage()
                    GPage.DEV -> DevPage(g) { draft = it }
                    GPage.MORE -> MorePage(g, onOpen = { page = it })
                    GPage.SYSTEM -> SystemPage(g) { draft = it }
                    GPage.VIDEO -> VideoPage()
                    else -> KeywordsPage(g) { draft = it }
                }
            }
        }
        return
    }

    GroupList(
        onCreate = { draft = Group(BlockGroups.newId(), ""); isNew = true; dialog = true },
        onEdit = { draft = it; isNew = false; dialog = true },
    )
    val d = draft
    if (dialog && d != null) {
        val close = { dialog = false; draft = null }
        AlertDialog(
            onDismissRequest = close,
            title = { Text(if (isNew) "חסימה חדשה" else "חסימה") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = d.name, onValueChange = { draft = d.copy(name = it.take(40)) },
                        label = { Text("שם החסימה") }, singleLine = true, colors = fieldColors(),
                        shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().testTag("group_name"),
                    )
                    DialogRow("זמני פעולה", if (d.schedule == null) "אופציונלי. ללא הגדרה - החסימה תעבוד תמיד" else "${d.schedule.windows.size} חלונות זמן", Modifier.testTag("group_times")) {
                        dialog = false; page = GPage.TIMES
                    }
                    DialogRow("הגדרת החסימה", itemsSummary(d), Modifier.testTag("group_settings")) {
                        dialog = false; page = GPage.SETTINGS
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = d.name.isNotBlank(),
                    onClick = { BlockGroups.upsert(d.copy(name = d.name.trim())); close() },
                    modifier = Modifier.testTag("group_save"),
                ) { Text(if (isNew) "יצירה" else "שמירה") }
            },
            dismissButton = { TextButton(onClick = close) { Text("ביטול") } },
        )
    }
}

private fun itemsSummary(g: Group): String {
    val parts = buildList {
        if (g.apps.isNotEmpty()) add("${g.apps.size} אפליקציות")
        if (g.settings.isNotEmpty()) add("${g.settings.size} הגדרות")
        if (g.keywords.isNotEmpty()) add("${g.keywords.size} מילות מפתח")
        if (g.blockPlay || g.blockApk) add("התקנות")
    }
    return if (parts.isEmpty()) "עדיין ריקה" else parts.joinToString(" · ")
}

@Composable
private fun DialogRow(title: String, summary: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Surface(
        onClick = onClick, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceContainer,
    ) {
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, fontWeight = FontWeight.Medium)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowLeft, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun GroupList(onCreate: () -> Unit, onEdit: (Group) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<Group?>(null) }
    val scheme = MaterialTheme.colorScheme
    val shown = BlockGroups.groups.filter { query.isBlank() || it.name.contains(query, true) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        PageTitle("חסימות")
        PrimaryButton("יצירת חסימה חדשה", onCreate, Modifier.testTag("group_new"), icon = Icons.Filled.Add)
        if (BlockGroups.groups.size > 4) OutlinedTextField(
            value = query, onValueChange = { query = it }, placeholder = { Text("חיפוש לפי שם") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(), modifier = Modifier.fillMaxWidth(),
        )
        if (shown.isEmpty()) {
            Text(
                if (BlockGroups.groups.isEmpty()) "עוד אין חסימות. צור חסימה ראשונה: בחר בה אפליקציות והגדרות לחסום, ואת הזמנים שבהם היא פועלת."
                else "לא נמצאה חסימה בשם הזה.",
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
            )
        } else Surface(shape = RoundedCornerShape(16.dp), color = scheme.surface, border = BorderStroke(1.dp, scheme.outlineVariant)) {
            Column {
                shown.forEachIndexed { i, g ->
                    var menu by remember { mutableStateOf(false) }
                    Row(
                        Modifier.fillMaxWidth().clickable { onEdit(g) }.padding(start = 16.dp, end = 4.dp, top = 10.dp, bottom = 10.dp)
                            .testTag("group_row_$i"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(g.name, fontWeight = FontWeight.Medium)
                            Text(
                                itemsSummary(g) + if (g.schedule != null) " · לפי זמנים" else "",
                                style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = g.enabled, onCheckedChange = { BlockGroups.setEnabled(g.id, it) })
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, contentDescription = "אפשרויות") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                DropdownMenuItem(text = { Text("עריכה") }, onClick = { menu = false; onEdit(g) })
                                DropdownMenuItem(text = { Text("מחיקה") }, onClick = { menu = false; confirmDelete = g })
                            }
                        }
                    }
                    if (i < shown.lastIndex) HorizontalDivider(color = scheme.outlineVariant)
                }
            }
        }
    }
    confirmDelete?.let { g ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("למחוק את \"${g.name}\"?") },
            text = { Text("החסימות שבקבוצה יוסרו, אלא אם הן מופיעות גם בקבוצה אחרת.") },
            confirmButton = { TextButton(onClick = { BlockGroups.delete(g.id); confirmDelete = null }) { Text("מחיקה") } },
            dismissButton = { TextButton(onClick = { confirmDelete = null }) { Text("ביטול") } },
        )
    }
}

@Composable
private fun TimesPage(g: Group, onChange: (Group) -> Unit, onDone: () -> Unit) {
    val form = remember { ScheduleForm(g.schedule) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "החסימה פועלת רק בחלונות הזמן שתוסיף. בלי חלונות היא פעילה תמיד. הזמנים חלים כרגע על חסימת האפליקציות שבקבוצה.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        form.Content()
        PrimaryButton("סיום", { onChange(g.copy(schedule = form.toSchedule())); onDone() }, Modifier.testTag("times_done"))
    }
}

@Composable
private fun SettingsPage(g: Group, onChange: (Group) -> Unit, onOpen: (GPage) -> Unit) {
    val appsCount = g.apps.size + listOf(g.blockPlay, g.blockApk).count { it }
    val moreCount = g.keywords.size
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text(
            "בחר מה החסימה הזו תחסום. כל קטגוריה נפתחת במסך משלה, ואפשר לשלב בין כמה קטגוריות.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TileGrid {
            tile { m -> ActionTile(Icons.Filled.Apps, "חסימת אפליקציות", if (appsCount == 0) "אפליקציות שלא ייפתחו, וחסימת התקנות" else "$appsCount נבחרו", m.testTag("gs_apps"), active = appsCount > 0) { onOpen(GPage.APPS) } }
            tile { m -> ActionTile(Icons.Filled.Settings, "חסימת חלקי הגדרות", if (g.settings.isEmpty()) "מסכי הגדרות שאי אפשר להיכנס אליהם" else "${g.settings.size} חסומים", m.testTag("gs_system"), active = g.settings.isNotEmpty()) { onOpen(GPage.SYSTEM) } }
            tile { m -> ActionTile(Icons.Filled.Wifi, "חסימות רשת", "בקרוב: חסימת אינטרנט", m.testTag("gs_net")) { onOpen(GPage.NET) } }
            tile { m -> ActionTile(Icons.Filled.Security, "חסימות נוספות", if (moreCount == 0) "מילות מפתח, וידאו וכלים מתקדמים" else "$moreCount מילות מפתח", m.testTag("gs_more"), active = moreCount > 0) { onOpen(GPage.MORE) } }
            tile { m -> ActionTile(Icons.Outlined.Tune, "בפיתוח", if (g.planned.isEmpty()) "${DEV_ITEMS.size} כלים שעוד לא פעילים" else "${g.planned.size} נבחרו", m.testTag("gs_dev"), active = g.planned.isNotEmpty()) { onOpen(GPage.DEV) } }
        }
    }
}

@Composable
private fun AppsCategory(g: Group, onChange: (Group) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SegmentedTabs(listOf("אפליקציות", "התקנות"), tab, { tab = it }, "gs_apps_tab_", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        Box(Modifier.weight(1f)) {
            if (tab == 0) AppsPage(g, onChange) else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
                Text(
                    "כאן חוסמים התקנה של אפליקציות חדשות. הבחירה לא משפיעה על אפליקציות שכבר מותקנות.",
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(bottom = 8.dp),
                )
                SwitchListRow("חסימת חנות Google Play", g.blockPlay, { onChange(g.copy(blockPlay = it)) }, supporting = "אי אפשר להתקין אפליקציות או להסיר אותן דרך חנות Google Play.")
                SwitchListRow("חסימת קובצי APK", g.blockApk, { onChange(g.copy(blockApk = it)) }, supporting = "אי אפשר להתקין אפליקציה מקובץ שהורד מהאינטרנט או הועבר למכשיר.")
            }
        }
    }
}

@Composable
private fun NetPage() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("חסימות רשת עדיין לא זמינות", style = MaterialTheme.typography.titleMedium)
        Text(
            "בקרוב כאן: חסימת אינטרנט לאפליקציה מסוימת, סינון אתרים, ואינטרנט רק דרך רשת מסוננת. אפשר לראות אותם כבר עכשיו בקטגוריה בפיתוח.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun MorePage(g: Group, onOpen: (GPage) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        FlatSection(null) {
            FlatRow(Icons.Filled.Security, "מילות מפתח", if (g.keywords.isEmpty()) "חוסם מסכים שמופיעה בהם מילה שתבחר" else "${g.keywords.size} מילים נבחרו", modifier = Modifier.testTag("gs_keywords")) { onOpen(GPage.KEYWORDS) }
            FlatRow(Icons.Filled.PlayCircle, "VideoStop", "מזהה נגני וידאו באפליקציות ובדפדפן ומאפשר לחסום אותם", modifier = Modifier.testTag("gs_video")) { onOpen(GPage.VIDEO) }
            FlatRow(Icons.Outlined.Tune, "כלים מתקדמים", "מיקוד, מצב מחויבות, חסימת אתרים, חסימה לפי מקום, מפתח NFC ושותף אחריות", modifier = Modifier.testTag("gs_tools")) { onOpen(GPage.TOOLS) }
        }
    }
}

@Composable
private fun AppsPage(g: Group, onChange: (Group) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember(AppsChanged.version) { launchableApps(ctx) }
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            "סמן את האפליקציות שלא ניתן יהיה לפתוח כל עוד החסימה פעילה.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        OutlinedTextField(
            value = query, onValueChange = { query = it }, placeholder = { Text("חיפוש אפליקציה") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            for (a in apps.filter { query.isBlank() || it.label.contains(query, true) }) {
                val chosen = a.pkg in g.apps
                Row(
                    Modifier.fillMaxWidth().clickable { onChange(g.copy(apps = if (chosen) g.apps - a.pkg else g.apps + a.pkg)) }.padding(vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    if (a.icon != null) Image(a.icon, contentDescription = null, modifier = Modifier.size(36.dp)) else Box(Modifier.size(36.dp))
                    Text(a.label, Modifier.weight(1f))
                    if (chosen) Icon(Icons.Filled.Check, contentDescription = "נבחרה", tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
    }
}

@Composable
private fun SystemPage(g: Group, onChange: (Group) -> Unit) {
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
        Text(
            "סמן את חלקי ההגדרות שייחסמו, למשל Wi-Fi, VPN או הרשאות. מי שינסה להיכנס אליהם לא יוכל להשתמש בהם.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 8.dp),
        )
        OutlinedTextField(
            value = query, onValueChange = { query = it }, placeholder = { Text("חיפוש בהגדרות") },
            leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
            singleLine = true, shape = RoundedCornerShape(16.dp), colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
        )
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Catalog.settings.groupBy { it.group }.forEach { (group, cats) ->
                val matches = cats.filter { cat ->
                    query.isBlank() || stringResource(cat.title).contains(query, true) || cat.keywords.any { it.contains(query, true) }
                }
                if (matches.isNotEmpty()) {
                    Text(stringResource(group.title), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))
                    matches.forEach { cat ->
                        SwitchListRow(
                            title = stringResource(cat.title),
                            checked = cat.id in g.settings,
                            onChange = { on -> onChange(g.copy(settings = if (on) g.settings + cat.id else g.settings - cat.id)) },
                            supporting = cat.parent?.let { Catalog.byId[it] }?.let { stringResource(R.string.search_in, stringResource(it.title)) },
                            icon = cat.icon,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun KeywordsPage(g: Group, onChange: (Group) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "כל מסך שבו מופיעה אחת המילים או הביטויים שתוסיף כאן ייחסם. למשל, אם תוסיף VPN, מסכים שכתוב בהם VPN ייחסמו. אפשר להוסיף כמה שרוצים.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextBox("מילה או ביטוי לחסימה", text, { text = it }, Modifier.fillMaxWidth())
        TonalButton("הוספה", {
            CustomKeyword.parse(text)?.let { onChange(g.copy(keywords = g.keywords + it)); text = "" }
        }, enabled = CustomKeyword.parse(text) != null)
        g.keywords.sorted().forEach { k ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(k, Modifier.weight(1f))
                TextButton(onClick = { onChange(g.copy(keywords = g.keywords - k)) }) { Text("הסרה") }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun VideoPage() {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("זיהוי מסכי וידאו ונגנים באפליקציות ובדפדפן.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(
            "ההגדרות כאן חלות על כל המכשיר, לא רק על החסימה הזו.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        VideoStopEditor()
    }
}

private class DevItem(val id: String, val section: String, val title: String, val info: String)

private val DEV_ITEMS = listOf(
    DevItem("suspend", "הגנות מערכת (Device Owner)", "השעיית אפליקציות ברמת המערכת", "האפליקציה אינה נפתחת בכלל, בלי כיסוי מסך. הכיסוי נשאר כגיבוי. עלול לדרוש טיפול בשירותי נגישות זרים."),
    DevItem("pdns", "הגנות מערכת (Device Owner)", "נעילת Private DNS לשרת מסנן", "קיבוע שרת DNS מסנן ונעילת ההגדרה, עם אימות אחרי החלה."),
    DevItem("a11y", "הגנות מערכת (Device Owner)", "חסימת שירותי נגישות זרים", "רק שירותים מאושרים (כולל של מגן) יכולים לפעול."),
    DevItem("profiles", "הגנות מערכת (Device Owner)", "חסימת משתמשים ופרופילים", "החלפת משתמש, פרופיל עבודה וחלל פרטי, וזיהוי פרופיל שנוצר בכל זאת."),
    DevItem("lockscreen", "הגנות מערכת (Device Owner)", "סגירת דליפות במסך הנעילה", "כיבוי תכונות מסך נעילה שאפשר לעקוף דרכן."),
    DevItem("clock", "הגנות מערכת (Device Owner)", "הגנת שעון", "מניעת שינוי תאריך ושעה והשוואה לשעון מונוטוני."),
    DevItem("watchdog", "הגנות מערכת (Device Owner)", "מחיל הגבלות מחדש", "החלה מחדש של כל ההגבלות באתחול, בשינוי רשת ובטיימר."),
    DevItem("do_airplane", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת מצב טיסה", "מונע הפעלת מצב טיסה."),
    DevItem("do_netreset", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת איפוס רשת", "מונע איפוס הגדרות רשת."),
    DevItem("do_location", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת שיתוף מיקום", "מונע שיתוף מיקום."),
    DevItem("do_sms", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת SMS", "מונע שליחת הודעות."),
    DevItem("do_calls", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת שיחות יוצאות", "מונע חיוג."),
    DevItem("do_capture", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת צילום מסך והקלטת תוכן", "מונע צילום ותפיסת מסך."),
    DevItem("do_bt", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת Bluetooth", "מונע שינוי והפעלה של Bluetooth."),
    DevItem("do_camera", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "כיבוי מצלמה", "דורש שינוי ב-AdminReceiver ולכן אישור מפורש."),
    DevItem("do_mic", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "חסימת ביטול השתקת מיקרופון", "מונע הפעלת המיקרופון."),
    DevItem("do_statusbar", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "נעילת שורת מצב", "מונע משיכת שורת ההתראות וההגדרות המהירות."),
    DevItem("do_play", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "הסתרת חנות Play", "הסתרת האפליקציה במקום כיסוי."),
    DevItem("do_frp", "הגנות נוספות (אזהרה: משפיע על שימוש רגיל)", "הגנת איפוס יצרן", "דורש חשבון מאושר אחרי איפוס."),
    DevItem("chrome", "רשת ואתרים", "מדיניות מנהלת לכרום", "רשימות חסימה והיתר של כתובות, SafeSearch, מצב מוגבל ביוטיוב וביטול גלישה בסתר."),
    DevItem("web_lists", "רשת ואתרים", "רשימת לבנים ושחורים לאתרים", "בקשה חוזרת מהקהילה, כולל ייבוא רשימה נפוצה."),
    DevItem("vpn_lock", "רשת ואתרים", "אינטרנט רק דרך רשת מסוננת", "VPN קבוע עם נעילה, כך שאין אינטרנט מחוץ לחיבור המאושר."),
    DevItem("app_net", "רשת ואתרים", "חסימת אינטרנט לאפליקציה", "VPN מקומי לאפליקציות החסומות בלבד, או פקודת מערכת עם Shizuku/Root."),
    DevItem("shorts", "חסימה בתוך אפליקציה", "Shorts, Reels ו-TikTok", "זיהוי משטח לפי מזהי תצוגה, עם מכסה נפרדת לכל משטח, מונה גלילות ובעיטה למסך הבית."),
    DevItem("node_picker", "חסימה בתוך אפליקציה", "בחירת רכיב מסך לחסימה", "בחירה ידנית של חלק באפליקציה שייחסם."),
    DevItem("wait_open", "חיכוך במקום חומה", "המתנה לפני פתיחה / החזק כדי לפתוח", "השעון רץ רק כשהאצבע על המסך."),
    DevItem("challenge", "חיכוך במקום חומה", "אתגר לפתיחה", "מאות לחיצות, כפתורים מוסתרים או אישור בטקסט."),
    DevItem("daily_two", "חיכוך במקום חומה", "2 דקות פעם ביום", "וכן אפליקציות חלופיות כבועות על מסך החסימה."),
    DevItem("jump_check", "חיכוך במקום חומה", "בדיקת קפיצה בין אפליקציות חסומות", "עצירה קצרה כשעוברים מחסומה לחסומה."),
    DevItem("device_quota", "חיכוך במקום חומה", "מכסה יומית ומגבלת פתיחות לכל המכשיר", "הגבלה כללית ולא רק לאפליקציה."),
    DevItem("media_stop", "חיכוך במקום חומה", "עצירת מדיה ברקע", "דרך MediaSession, דורש גישה להתראות."),
    DevItem("grayscale", "חיכוך במקום חומה", "גווני אפור לאפליקציה", "דורש הרשאה שנתנת ב-ADB."),
    DevItem("emergency", "חיכוך במקום חומה", "בלם חירום", "לזמן קבוע הכול ננעל, ללא השהיה, וסיום מוקדם דורש המתנה."),
    DevItem("add_only", "נעילות ושחרור חכמים", "נעילת הוספה בלבד", "אפשר להחמיר חוק נעול אך לא להקל."),
    DevItem("install_wait", "נעילות ושחרור חכמים", "המתנה להתקנה", "אפליקציה מוגבלת מחכה 24 שעות ומאושרת בחלון זמן קבוע."),
    DevItem("key_timer", "נעילות ושחרור חכמים", "מפתח חד-פעמי ושעון נעילה", "מפתח נשמר רק כגיבוב, נעילה שמסתיימת מעצמה, והמתנה ארוכה אחרי \"שכחתי קוד\"."),
    DevItem("home", "מסך בית מוגבל", "רשימת מותרים במסך הבית", "משגר שמציג רק אפליקציות מאושרות ואנשי קשר. מוצר שונה מנעילת אפליקציות, נחליט אם בכלל."),
    DevItem("dnd", "אחר", "לא להפריע כברירת מחדל והשבתה מלאה של אפליקציה", "כולל אייקון והתראות."),
    DevItem("earned", "אחר", "זמן מסך שמרוויחים במשימות", "ההורה מאשר משימות."),
    DevItem("radio", "אחר", "חסימת אפליקציית רדיו", "בקשה מהקהילה."),
    DevItem("add_user", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת הוספת משתמשים", "מונע יצירת משתמשים, פרופילים ואורחים."),
    DevItem("remove_user", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת הסרת משתמשים", "מונע מחיקת משתמשים קיימים."),
    DevItem("remove_profile", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת הסרת פרופיל עבודה", "מונע מחיקת פרופיל עבודה מנוהל."),
    DevItem("modify_accounts", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת שינוי חשבונות", "מונע הוספה, הסרה או שינוי של חשבונות."),
    DevItem("adjust_volume", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת שינוי עוצמת שמע", "נועל את עוצמת השמע."),
    DevItem("ambient", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת תצוגת התראות במסך כבוי", "המסך לא נדלק להציג התראות."),
    DevItem("autofill", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת מילוי אוטומטי", "מונע שירותי מילוי אוטומטי של סיסמאות ונתונים."),
    DevItem("credentials", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת התקנת אישורי אבטחה", "מונע ניהול והתקנת תעודות."),
    DevItem("cfg_location", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת שינוי הגדרות מיקום", "מונע כיבוי GPS ושינוי הגדרות מיקום."),
    DevItem("dev_options", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת אפשרויות למפתחים", "מונע גישה ושינוי של אפשרויות מפתחים וניפוי שגיאות."),
    DevItem("factory_reset", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת איפוס להגדרות יצרן", "מונע איפוס מתפריט ההגדרות."),
    DevItem("safe_boot", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת מצב בטוח", "מונע אתחול ל-Safe Mode."),
    DevItem("printing", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת הדפסה", "חוסם הדפסת מסמכים ותמונות."),
    DevItem("error_dialogs", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת דיאלוג שגיאות מערכת", "מונע חלונות כמו אפליקציה קרסה."),
    DevItem("set_user_icon", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת שינוי תמונת פרופיל", "מונע שינוי תמונת הפרופיל במכשיר."),
    DevItem("wallpaper", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת שינוי טפט", "מונע שינוי תמונת הרקע."),
    DevItem("password_change", "הגבלות מערכת נוספות (SecureGuardMDM)", "חסימת שינוי סיסמה", "מונע שינוי סיסמת המכשיר."),
    DevItem("keyguard", "הגבלות מערכת נוספות (SecureGuardMDM)", "השבתת מסך הנעילה", "מבטל את מסך הנעילה. מיועד למכשירי קיוסק."),
    DevItem("wifi", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת Wi-Fi", "מונע התחברות לרשתות ושינוי הגדרות Wi-Fi."),
    DevItem("mobile_data", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת גלישה סלולרית", "מונע שימוש בנתונים סלולריים."),
    DevItem("mobile_cfg", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת שינוי הגדרות סלולר", "מונע שינוי APN והגדרות הרשת הסלולרית."),
    DevItem("roaming", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת גלישה בנדידה", "מונע נתונים מחוץ למדינת הבית."),
    DevItem("tethering", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת נקודה חמה", "מונע שיתוף אינטרנט."),
    DevItem("vpn_settings", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת הגדרות VPN", "מונע גישה למסך הגדרות ה-VPN."),
    DevItem("pdns_cfg", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת הגדרת Private DNS", "מונע שינוי DNS פרטי."),
    DevItem("bt_share", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת שיתוף בלוטות'", "מונע שליחה וקבלה של קבצים בבלוטות'."),
    DevItem("beam", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת שיתוף ב-NFC", "מונע Android Beam ושיתוף NFC דומה."),
    DevItem("cell_broadcast", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת הגדרות שידור סלולרי", "מונע שינוי התראות חירום ושידורים."),
    DevItem("usb_transfer", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת העברת קבצים ב-USB", "מונע העברת קבצים למחשב ומהמחשב."),
    DevItem("mount_media", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת מדיה חיצונית", "מונע קריאת כרטיסי זיכרון והתקני USB OTG."),
    DevItem("incoming_calls", "תקשורת, רשת וחומרה (SecureGuardMDM)", "חסימת טלפון לגמרי", "משבית את החייגן המקורי ומתקין חייגן חלופי ללא שיחות."),
    DevItem("apps_control", "אפליקציות ומכשיר (SecureGuardMDM)", "חסימת ניהול אפליקציות", "מונע עצירה בכוח, ניקוי מטמון וניקוי נתונים. מגן על מגן עצמו."),
    DevItem("install_apps", "אפליקציות ומכשיר (SecureGuardMDM)", "חסימת התקנת כל האפליקציות", "מונע התקנה מכל מקור."),
    DevItem("unknown_sources", "אפליקציות ומכשיר (SecureGuardMDM)", "חסימת התקנת APK ממקורות לא ידועים", "מונע התקנה מחוץ לחנות."),
    DevItem("uninstall_apps", "אפליקציות ומכשיר (SecureGuardMDM)", "חסימת הסרת התקנה", "מונע הסרת אפליקציות קיימות."),
    DevItem("uninstall_protect", "אפליקציות ומכשיר (SecureGuardMDM)", "הגנה מהסרה לאפליקציה מוגדרת", "מונע הסרה של אפליקציה נבחרת (setUninstallBlocked)."),
    DevItem("updates", "אפליקציות ומכשיר (SecureGuardMDM)", "השבתת כל העדכונים", "מונע עדכוני אפליקציות ומערכת."),
    DevItem("netfree_only", "אפליקציות ומכשיר (SecureGuardMDM)", "מצב נטפרי בלבד", "חוסם כל תעבורה אם החיבור אינו מסונן על ידי נטפרי."),
    DevItem("force_vpn_app", "אפליקציות ומכשיר (SecureGuardMDM)", "כפיית VPN תמידי עם נעילה", "מגדיר אפליקציית VPN נבחרת (למשל NetGuard) כ-Always-On עם נעילה."),
    DevItem("install_protect_vpn", "אפליקציות ומכשיר (SecureGuardMDM)", "התקנה והגנה על אפליקציית סינון", "מתקין אפליקציית רשת ומונע את הסרתה."),
    DevItem("kiosk_lock", "קיוסק", "מצב קיוסק: אפליקציות מותרות", "Lock Task עם רשימת אפליקציות, משגר בית קבוע ושחרור מנהל זמני."),
    DevItem("kiosk_nav", "קיוסק", "שומר ניווט בקיוסק", "חסימת סכמות כמו intent, javascript, file, market, tel ו-sms."),
    DevItem("kiosk_site", "קיוסק", "קיוסק אתר יחיד", "WebView מוגבל לכתובת HTTPS אחת."),
    DevItem("kiosk_crash", "קיוסק", "שמירה מקריסות בקיוסק", "אחרי כמה קריסות נשארים בקיוסק ולא משחררים."),
    DevItem("self_protect", "עמידות ואכיפה (ממחקר GPT)", "הגנה על מגן עצמו", "מניעת עצירה בכוח, ניקוי נתונים ומטמון של מגן (kidctl)."),
    DevItem("net_by_type", "עמידות ואכיפה (ממחקר GPT)", "חסימת אינטרנט לפי סוג רשת", "Wi-Fi בלבד או סלולר בלבד לכל אפליקציה."),
    DevItem("temp_allow", "עמידות ואכיפה (ממחקר GPT)", "התרה זמנית", "שחרור קצר, למשל 15 דקות, שחוזר לחסימה."),
    DevItem("new_app", "עמידות ואכיפה (ממחקר GPT)", "מצב אפליקציה חדשה", "אפליקציה שהותקנה: לשאול, להתיר או לחסום אוטומטית."),
    DevItem("maintenance", "עמידות ואכיפה (ממחקר GPT)", "חלון תחזוקה", "שחרור זמני עם אימות החזרה ושחזור אוטומטי."),
    DevItem("fail_closed", "עמידות ואכיפה (ממחקר GPT)", "נכשל סגור", "כשאי אפשר לאמת את המצב, נוהגים כאילו החסימה פעילה."),
    DevItem("ladder", "עמידות ואכיפה (ממחקר GPT)", "סדר החלטות קבוע", "חסימה מוחלטת, חריגה מתקציב, השהיה והחזקה, בסדר ידוע."),
    DevItem("trusted_clock", "עמידות ואכיפה (ממחקר GPT)", "שעון מהימן", "שעון מבוסס שרת זמן שחסין לשינוי שעון במכשיר."),
    DevItem("tamper", "עמידות ואכיפה (ממחקר GPT)", "ניטור ניסיונות עקיפה", "USB, שעון, ADB, מסך נעילה וניסיונות כושלים."),
    DevItem("health", "עמידות ואכיפה (ממחקר GPT)", "בדיקת בריאות ההגנה", "DNS, VPN ועדכונים. מצב לא ידוע לא נחשב תקין."),
    DevItem("remote_wipe", "סיכון גבוה: לא מומלץ בינתיים", "איפוס מכשיר מרחוק או לפי טריגר", "מסוכן: מחיקת כל המידע. רק עם אישור כפול והמתנה, ולא ברירת מחדל."),
    DevItem("huge_dns", "סיכון גבוה: לא מומלץ בינתיים", "רשימות DNS ענקיות", "מאות אלפי דומיינים. כבד ופוגע בפרטיות. רק רשימה קטנה ושקופה."),
)

private fun devNeeds(section: String): String = when {
    section.startsWith("רשת") -> "דורש הרשאת VPN, ובחלק מהכלים גם שמגן יהיה בעל המכשיר (Device Owner)."
    section.startsWith("חסימה בתוך") -> "דורש הרשאת נגישות."
    section.startsWith("חיכוך") -> "דורש הרשאת נגישות והצגה מעל אפליקציות."
    section.startsWith("נעילות") -> "לא דורש הרשאה מיוחדת."
    section.startsWith("עמידות") -> "פנימי למגן, לא דורש הרשאה מיוחדת."
    section.startsWith("סיכון") -> "לא מומלץ להפעיל. נשמר כאן רק כדי שנחליט בהמשך."
    else -> "דורש שמגן יהיה בעל המכשיר (Device Owner)."
}

@Composable
private fun DevPage(g: Group, onChange: (Group) -> Unit) {
    var open by remember { mutableStateOf<DevItem?>(null) }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        Text(
            "כלים שעדיין לא פעילים. אפשר לבחור אותם עכשיו והבחירה נשמרת בחסימה, אבל הם יתחילו לחסום רק אחרי שנסיים לפתח אותם. לחיצה על שורה מציגה הסבר מלא.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(vertical = 8.dp),
        )
        val sections = DEV_ITEMS.map { it.section }.distinct()
        sections.forEachIndexed { i, sec ->
            FlatSection(sec, divider = i != sections.lastIndex) {
                for (it in DEV_ITEMS.filter { d -> d.section == sec }) {
                    Row(
                        Modifier.fillMaxWidth().clickable { open = it }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(it.title, fontWeight = FontWeight.Medium)
                            Text(it.info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2)
                        }
                        Switch(checked = it.id in g.planned, onCheckedChange = { on -> onChange(g.copy(planned = if (on) g.planned + it.id else g.planned - it.id)) })
                    }
                }
            }
        }
    }
    open?.let { d ->
        val chosen = d.id in g.planned
        AlertDialog(
            onDismissRequest = { open = null },
            title = { Text(d.title) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(d.info)
                    Text(devNeeds(d.section), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("מצב: בפיתוח. הבחירה נשמרת אבל עדיין לא נאכפת על המכשיר.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = {
                TextButton(onClick = { onChange(g.copy(planned = if (chosen) g.planned - d.id else g.planned + d.id)); open = null }) {
                    Text(if (chosen) "הסרה מהחסימה" else "הוספה לחסימה")
                }
            },
            dismissButton = { TextButton(onClick = { open = null }) { Text("סגירה") } },
        )
    }
}
