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

private enum class GPage { LIST, TIMES, SETTINGS, APPS, SYSTEM, NET, MORE, KEYWORDS, VIDEO, TOOLS }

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
            page = when (page) { GPage.APPS, GPage.SYSTEM, GPage.NET, GPage.MORE -> GPage.SETTINGS; GPage.KEYWORDS, GPage.VIDEO, GPage.TOOLS -> GPage.MORE; else -> GPage.LIST }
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 16.dp)) {
        TileGrid {
            tile { m -> ActionTile(Icons.Filled.Apps, "חסימת אפליקציות", if (appsCount == 0) "לא מוגדר" else "$appsCount פריטים", m.testTag("gs_apps"), active = appsCount > 0) { onOpen(GPage.APPS) } }
            tile { m -> ActionTile(Icons.Filled.Settings, "חסימת חלקי הגדרות", if (g.settings.isEmpty()) "לא מוגדר" else "${g.settings.size} חסומים", m.testTag("gs_system"), active = g.settings.isNotEmpty()) { onOpen(GPage.SYSTEM) } }
            tile { m -> ActionTile(Icons.Filled.Wifi, "חסימות רשת", "בקרוב", m.testTag("gs_net")) { onOpen(GPage.NET) } }
            tile { m -> ActionTile(Icons.Filled.Security, "חסימות נוספות", if (moreCount == 0) "מילות מפתח, VideoStop, כלים" else "$moreCount מילות מפתח", m.testTag("gs_more"), active = moreCount > 0) { onOpen(GPage.MORE) } }
        }
    }
}

@Composable
private fun AppsCategory(g: Group, onChange: (Group) -> Unit) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        SegmentedTabs(listOf("אפליקציות", "התקנות"), tab, { tab = it }, "gs_apps_tab_", Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        Box(Modifier.weight(1f)) {
            if (tab == 0) AppsPage(g, onChange) else Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
                SwitchListRow("חסימת Google Play", g.blockPlay, { onChange(g.copy(blockPlay = it)) }, supporting = "מונעת התקנה והסרה דרך החנות")
                SwitchListRow("חסימת קובצי APK", g.blockApk, { onChange(g.copy(blockApk = it)) }, supporting = "מונעת התקנה מקובץ")
            }
        }
    }
}

@Composable
private fun NetPage() {
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("חסימות רשת עדיין לא זמינות.", style = MaterialTheme.typography.bodyLarge)
    }
}

@Composable
private fun MorePage(g: Group, onOpen: (GPage) -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)) {
        FlatSection(null) {
            FlatRow(Icons.Filled.Security, "מילות מפתח", if (g.keywords.isEmpty()) "לא הוגדרו" else "${g.keywords.size} מילות מפתח", modifier = Modifier.testTag("gs_keywords")) { onOpen(GPage.KEYWORDS) }
            FlatRow(Icons.Filled.PlayCircle, "VideoStop", "זיהוי וחסימת נגני וידאו", modifier = Modifier.testTag("gs_video")) { onOpen(GPage.VIDEO) }
            FlatRow(Icons.Outlined.Tune, "כלים מתקדמים", "מיקוד, מחויבות, אתרים, מקום, NFC, שותף אחריות", modifier = Modifier.testTag("gs_tools")) { onOpen(GPage.TOOLS) }
        }
    }
}

@Composable
private fun AppsPage(g: Group, onChange: (Group) -> Unit) {
    val ctx = LocalContext.current
    val apps = remember(AppsChanged.version) { launchableApps(ctx) }
    var query by rememberSaveable { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(horizontal = 16.dp)) {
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
            "מסך שמופיע בו אחד הביטויים האלה ייחסם. אפשר לכתוב שם של מסך, למשל Wi-Fi או VPN.",
            style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TextBox("מילת מפתח", text, { text = it }, Modifier.fillMaxWidth())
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
        VideoStopEditor()
    }
}
