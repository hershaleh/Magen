package app.magen.lock.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.MoreVert
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.magen.lock.EventLog
import app.magen.lock.EventSeverity
import app.magen.lock.EventState
import app.magen.lock.GuardService
import app.magen.lock.MagenEvent
import app.magen.lock.formatEventTime
import app.magen.lock.severityLabel
import app.magen.lock.stateLabel
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

private fun relativeTime(time: Long): String {
    val diff = System.currentTimeMillis() - time
    val min = diff / 60_000
    return when {
        diff < 60_000 -> "עכשיו"
        min < 60 -> "לפני $min דק׳"
        min < 24 * 60 -> "לפני ${min / 60} שע׳"
        else -> DateFormat.getDateInstance(DateFormat.SHORT).format(Date(time))
    }
}

private fun dayKey(time: Long): Int {
    val c = Calendar.getInstance().apply { timeInMillis = time }
    return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
}

private fun dayLabel(time: Long): String {
    val today = dayKey(System.currentTimeMillis())
    val k = dayKey(time)
    return when {
        k == today -> "היום"
        k == dayKey(System.currentTimeMillis() - 86_400_000L) -> "אתמול"
        else -> DateFormat.getDateInstance(DateFormat.MEDIUM).format(Date(time))
    }
}

private fun severityIcon(e: MagenEvent): ImageVector = when {
    e.state == EventState.RESOLVED -> Icons.Filled.CheckCircle
    e.severity == EventSeverity.CRITICAL -> Icons.Filled.Error
    e.severity == EventSeverity.HIGH || e.severity == EventSeverity.MEDIUM -> Icons.Filled.Warning
    else -> Icons.Filled.Info
}

/** The notification centre: a plain feed grouped by day, one filter row, details in a bottom sheet. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EventLogPanel(title: String, subtitle: String, showProtectionStatus: Boolean, onOpenSettings: (() -> Unit)? = null) {
    var filter by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var searching by rememberSaveable { mutableStateOf(false) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var menu by remember { mutableStateOf(false) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }
    var previewExport by rememberSaveable { mutableStateOf(false) }
    var retention by rememberSaveable { mutableStateOf(false) }
    var retentionText by rememberSaveable { mutableStateOf(EventLog.retentionDays?.toString() ?: "") }
    val context = LocalContext.current
    LaunchedEffect(Unit) { EventLog.onScreenOpened() }

    val all = EventLog.filtered(null, null, filter == 1, query)
    val shown = when (filter) {
        2 -> all.filter { it.state != EventState.RESOLVED }
        3 -> all.filter { it.severity == EventSeverity.CRITICAL || it.severity == EventSeverity.HIGH }
        else -> all
    }.sortedByDescending { it.updatedAt }
    val unread = EventLog.unreadCount()
    val running = GuardService.instance != null

    LazyColumn(Modifier.fillMaxSize(), contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 20.dp, vertical = 12.dp)) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    if (title.isNotBlank()) Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    if (subtitle.isNotBlank()) Text(subtitle, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { searching = !searching; if (!searching) query = "" }) { Icon(Icons.Outlined.Search, "חיפוש") }
                if (onOpenSettings != null) IconButton(onClick = onOpenSettings) { Icon(Icons.Outlined.Settings, "הגדרות התראות") }
                Box {
                    IconButton(onClick = { menu = true }) { Icon(Icons.Outlined.MoreVert, "עוד") }
                    DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                        DropdownMenuItem(text = { Text("סמן הכול כנקרא") }, onClick = { EventLog.markAllRead(); menu = false })
                        DropdownMenuItem(text = { Text("סמן הכול כלא נקרא") }, onClick = { EventLog.markAllUnread(); menu = false })
                        DropdownMenuItem(text = { Text("ייצוא דוח") }, onClick = { previewExport = true; menu = false })
                        DropdownMenuItem(text = { Text("תקופת שמירה") }, onClick = { retention = true; menu = false })
                        DropdownMenuItem(text = { Text("מחיקת כל היומן") }, onClick = { confirmClear = true; menu = false })
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        if (showProtectionStatus) {
            item {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(bottom = 10.dp)) {
                    Box(Modifier.size(10.dp).background(if (running) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.error, CircleShape))
                    Text(if (running) "שירות ההגנה פועל" else "שירות ההגנה אינו פועל", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
        if (searching) {
            item {
                TextBox("חיפוש לפי אירוע, אפליקציה או פרטים", query, { query = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp))
            }
        }
        item {
            Row(Modifier.fillMaxWidth().horizontalScrollCompat(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("הכול", if (unread > 0) "לא נקראו ($unread)" else "לא נקראו", "דורש טיפול", "חשובים").forEachIndexed { i, label ->
                    FilterChip(selected = filter == i, onClick = { filter = i }, label = { Text(label, maxLines = 1) })
                }
            }
            Spacer(Modifier.height(6.dp))
        }
        if (shown.isEmpty()) {
            item {
                Column(Modifier.fillMaxWidth().padding(top = 56.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Icon(Icons.Outlined.NotificationsNone, null, Modifier.size(56.dp), tint = MaterialTheme.colorScheme.outline)
                    Text(
                        if (EventLog.events.isEmpty()) "עדיין לא נרשמו אירועים. שינויים בהגדרות ואירועי הגנה יופיעו כאן."
                        else "לא נמצאו אירועים התואמים לסינון.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            var lastDay = -1
            shown.forEach { e ->
                val k = dayKey(e.updatedAt)
                if (k != lastDay) {
                    lastDay = k
                    item(key = "day$k") {
                        Text(dayLabel(e.updatedAt), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 14.dp, bottom = 4.dp))
                    }
                }
                item(key = e.id) {
                    EventItem(e) { EventLog.markRead(e.id); selectedId = e.id }
                }
            }
        }
    }

    val selected = selectedId?.let { EventLog.find(it) }
    if (selected != null) {
        val ctx = LocalContext.current
        val repair = if (selected.state != EventState.RESOLVED) repairIntent(ctx.packageName, selected.type) else null
        ModalBottomSheet(onDismissRequest = { selectedId = null }) {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 28.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    SeverityBadge(selected)
                    Column {
                        Text(selected.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("${severityLabel(selected.severity)} · ${stateLabel(selected.state)}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                Text(selected.message, style = MaterialTheme.typography.bodyLarge)
                Text("מופעים: ${selected.occurrences} · נוצר ${formatEventTime(selected.createdAt)} · עודכן ${formatEventTime(selected.updatedAt)}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (repair != null) {
                    Button(onClick = { runCatching { ctx.startActivity(repair.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }, modifier = Modifier.fillMaxWidth()) { Text("פתח את ההגדרה לתיקון") }
                    Text("האירוע ייסגר רק אחרי שמגן יאמת שהתקלה נפתרה.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                if (selected.technical.isNotBlank()) {
                    HorizontalDivider()
                    Text("פרטים טכניים", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    Text(selected.technical, style = MaterialTheme.typography.bodySmall)
                }
                if (selected.history.isNotEmpty()) {
                    HorizontalDivider()
                    Text("היסטוריה", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                    selected.history.forEach { Text("• $it", style = MaterialTheme.typography.bodySmall) }
                }
                TextButton(onClick = { EventLog.markRead(selected.id, false); selectedId = null }) { Text("סמן כלא נקרא") }
            }
        }
    }
    if (retention) {
        AlertDialog(
            onDismissRequest = { retention = false },
            title = { Text("תקופת שמירה") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextBox("ימים (ריק = ללא הגבלה)", retentionText, { v ->
                        retentionText = v.filter { it.isDigit() }.take(4)
                        EventLog.setRetention(retentionText.toIntOrNull())
                    }, Modifier.fillMaxWidth())
                    Text("השינוי חל מיד גם על אירועים ישנים שנפתרו. אירועים פתוחים נשמרים תמיד.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            },
            confirmButton = { TextButton(onClick = { retention = false }) { Text("סגירה") } },
        )
    }
    if (previewExport) {
        val report = remember { EventLog.exportText() }
        AlertDialog(
            onDismissRequest = { previewExport = false },
            title = { Text("תצוגה מקדימה של הדוח") },
            text = {
                Column(Modifier.height(380.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("בדוק שאין בדוח מידע אישי שאינך רוצה לחשוף לפני השיתוף.", style = MaterialTheme.typography.bodySmall)
                    Text(report, style = MaterialTheme.typography.bodySmall)
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val send = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, "Magen — דוח אירועים")
                        putExtra(Intent.EXTRA_TEXT, report)
                    }
                    runCatching { context.startActivity(Intent.createChooser(send, "ייצוא דוח אירועים")) }
                    previewExport = false
                }) { Text("שיתוף") }
            },
            dismissButton = { TextButton(onClick = { previewExport = false }) { Text("ביטול") } },
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("מחיקת כל יומן האירועים?") },
            text = { Text("כל האירועים וההיסטוריה המקומית יימחקו. לא ניתן לבטל פעולה זו.") },
            confirmButton = { TextButton(onClick = { EventLog.clearAll(); confirmClear = false }) { Text("מחיקה") } },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("ביטול") } },
        )
    }
}

@Composable
private fun Modifier.horizontalScrollCompat(): Modifier = this.then(Modifier.horizontalScroll(rememberScrollState()))

@Composable
private fun SeverityBadge(e: MagenEvent) {
    val cs = MaterialTheme.colorScheme
    val (bg, fg) = when {
        e.state == EventState.RESOLVED -> cs.secondaryContainer to cs.secondary
        e.severity == EventSeverity.CRITICAL || e.severity == EventSeverity.HIGH -> cs.errorContainer to cs.error
        e.severity == EventSeverity.MEDIUM -> cs.tertiaryContainer to cs.tertiary
        else -> cs.primaryContainer to cs.primary
    }
    Box(Modifier.size(40.dp).background(bg, CircleShape), contentAlignment = Alignment.Center) {
        Icon(severityIcon(e), null, tint = fg, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun EventItem(event: MagenEvent, onClick: () -> Unit) {
    Column {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 12.dp),
            verticalAlignment = Alignment.Top,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            SeverityBadge(event)
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(event.title, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge, fontWeight = if (event.read) FontWeight.Normal else FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    Text(relativeTime(event.updatedAt), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Text(event.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    if (event.state != EventState.RESOLVED) add(stateLabel(event.state))
                    if (event.occurrences > 1) add("×${event.occurrences}")
                }
                if (meta.isNotEmpty()) Text(meta.joinToString(" · "), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
            }
            if (!event.read) Box(Modifier.padding(top = 6.dp).size(9.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
        }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f))
    }
}

/** The settings screen that fixes an open event of [type], or null when there is nothing to open. */
private fun repairIntent(pkg: String, type: String): Intent? = when {
    type.contains("accessibility") -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
    type.contains("notification") -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
    type.contains("background") -> Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)
    type.contains("location") -> Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$pkg"))
    else -> null
}
