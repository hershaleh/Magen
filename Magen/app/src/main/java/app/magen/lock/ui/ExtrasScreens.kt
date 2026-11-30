package app.magen.lock.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.nfc.NfcAdapter
import android.nfc.Tag
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Contactless
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import app.magen.lock.Bio
import app.magen.lock.ExtrasRuntime
import app.magen.lock.ExtrasStore
import app.magen.lock.Store
import app.magen.lock.core.Commitment
import app.magen.lock.core.Focus
import app.magen.lock.core.FocusPhase
import app.magen.lock.core.Accountability
import app.magen.lock.core.Place
import app.magen.lock.core.PlaceRule
import app.magen.lock.core.WebFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ---- shared pieces ---------------------------------------------------------------------------------

@Composable
private fun ToolPage(title: String, subtitle: String? = null, content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ToolCard(title: String? = null, note: String? = null, content: @Composable () -> Unit) {
    Surface(
        Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (title != null) Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            if (note != null) Text(note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

@Composable
private fun Hint(text: String, warn: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEachIndexed { i, o -> FilterChip(selected = selected == i, onClick = { onSelect(i) }, label = { Text(o) }) }
    }
}

@Composable
private fun ToolRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, summary: String, status: String?, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.surface, border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            Surface(shape = RoundedCornerShape(14.dp), color = MaterialTheme.colorScheme.primaryContainer) {
                Icon(icon, null, Modifier.padding(10.dp).size(24.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
            }
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
                Text(summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                if (status != null) Text(status, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
            }
            Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

private fun clock(ms: Long): String {
    val s = (ms.coerceAtLeast(0) + 999) / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%02d:%02d".format(m, sec)
}

@Composable
private fun rememberTicker(): Int {
    var t by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); t++ } }
    return t
}

// ---- app picker ---------------------------------------------------------------------------------------

private class XApp(val pkg: String, val label: String, val icon: androidx.compose.ui.graphics.ImageBitmap)

private fun xLaunchableApps(ctx: Context): List<XApp> {
    val pm = ctx.packageManager
    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
    return pm.queryIntentActivities(intent, 0)
        .filter { it.activityInfo.packageName != ctx.packageName }
        .distinctBy { it.activityInfo.packageName }
        .mapNotNull { ri ->
            runCatching { XApp(ri.activityInfo.packageName, ri.loadLabel(pm).toString(), ri.loadIcon(pm).toBitmap(96, 96).asImageBitmap()) }.getOrNull()
        }
        .sortedBy { it.label.lowercase() }
}

/** Full-page multi-select list of the apps that can be opened. */
@Composable
private fun AppPicker(title: String, initial: Set<String>, onDone: (Set<String>) -> Unit) {
    val ctx = LocalContext.current
    val apps by produceState<List<XApp>?>(null) { value = withContext(Dispatchers.Default) { xLaunchableApps(ctx) } }
    var chosen by remember { mutableStateOf(initial) }
    var q by rememberSaveable { mutableStateOf("") }
    BackHandler { onDone(chosen) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onDone(chosen) }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "סיום") }
            Text(title, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            TextButton(onClick = { onDone(chosen) }) { Text("סיום (${chosen.size})") }
        }
        TextBox("חיפוש אפליקציה", q, { q = it }, Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp))
        val list = apps
        if (list == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { androidx.compose.material3.CircularProgressIndicator() }
        } else {
            val shown = list.filter { q.isBlank() || it.label.contains(q.trim(), true) }
            LazyColumn(Modifier.fillMaxSize()) {
                items(shown, key = { it.pkg }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { chosen = if (a.pkg in chosen) chosen - a.pkg else chosen + a.pkg }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Image(a.icon, null, Modifier.size(40.dp))
                        Text(a.label, Modifier.weight(1f), maxLines = 1)
                        Checkbox(checked = a.pkg in chosen, onCheckedChange = { chosen = if (it) chosen + a.pkg else chosen - a.pkg })
                    }
                }
            }
        }
    }
}

// ---- hub ------------------------------------------------------------------------------------------------

@Composable
fun ToolsHub(onExit: () -> Unit = {}) {
    var page by rememberSaveable { mutableStateOf<String?>(null) }
    BackHandler(enabled = page != null) { page = null }
    val seen = remember { NavReset.tick }
    LaunchedEffect(NavReset.tick) { if (NavReset.tick != seen) page = null }
    val p = page
    if (p != null) {
        Column(Modifier.fillMaxSize()) {
            BackBar(onBack = { page = null }, description = "חזרה לכלים")
            Box(Modifier.weight(1f)) {
                when (p) {
                    "focus" -> FocusPage()
                    "commit" -> CommitPage()
                    "web" -> WebPage()
                    "places" -> PlacesPage()
                    "key" -> KeyPage()
                    "partner" -> PartnerPage()
                    else -> ApprovePage()
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
    BackBar(onBack = onExit)
    Box(Modifier.weight(1f)) {
    ToolPage("כלים מתקדמים", "מיקוד, מחויבות, אתרים, מקומות, מפתח פיזי ושותף אחריות.") {
        val n = ExtrasStore.now()
        val fs = Focus.state(ExtrasStore.focus, n)
        ToolRow(Icons.Outlined.Timer, "סשני מיקוד", "פומודורו: חוסם הכול חוץ מהרשימה המותרת.", if (fs.phase != FocusPhase.NONE) "פעיל · ${clock(fs.totalRemainingMs)}" else null) { page = "focus" }
        ToolRow(Icons.Outlined.Lock, "מצב מחויבות", "נעילת שינויי ההגדרות עד זמן שנקבע, בלי ביטול.", if (ExtrasStore.commitmentActive()) "פעיל · ${Commitment.remainingText(ExtrasStore.commitUntil, n)}" else null) { page = "commit" }
        ToolRow(Icons.Outlined.Language, "חסימת אתרים", "סינון כתובות בדפדפן, וסינון DNS לחיפוש בטוח.", if (ExtrasStore.webEnabled) "פעיל" else null) { page = "web" }
        ToolRow(Icons.Outlined.Place, "תנאים לפי מקום", "כללי חסימה שחלים רק כשאתה במקום מסוים.", if (ExtrasStore.placeRules.isNotEmpty()) "${ExtrasStore.placeRules.size} כללים" else null) { page = "places" }
        ToolRow(Icons.Outlined.Contactless, "מפתח פיזי (NFC)", "תג שמחליף את הקוד, ומחזיקים אותו אצל מישהו אחר.", if (ExtrasStore.keyHash != null) "מוגדר" else null) { page = "key" }
        ToolRow(Icons.Outlined.Favorite, "שותף אחריות", "התראות ודוחות לאדם נוסף, ובקשת עוד זמן שהוא מאשר.", if (ExtrasStore.partnerPhone.isNotBlank() || ExtrasStore.partnerSecret.isNotBlank()) "מוגדר" else null) { page = "partner" }
        ToolRow(Icons.Outlined.Favorite, "אני השותף של מישהו", "אישור בקשות עוד זמן שנשלחו אליך.", null) { page = "approve" }
    }
    }
    }
}

// ---- focus ---------------------------------------------------------------------------------------------

@Composable
private fun FocusPage() {
    var picking by remember { mutableStateOf(false) }
    var allowed by remember { mutableStateOf(ExtrasStore.focus?.allowed ?: emptySet<String>()) }
    if (picking) {
        AppPicker("אפליקציות מותרות במיקוד", allowed) { allowed = it; picking = false }
        return
    }
    rememberTicker()
    var confirmEnd by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val st = Focus.state(ExtrasStore.focus, ExtrasStore.now())
    if (confirmEnd) {
        PinGate(title = "סיום מיקוד", subtitle = "הזן קוד כדי לסיים את הסשן", onCancel = { confirmEnd = false }) {
            confirmEnd = false
            if (!ExtrasStore.stopFocus()) Toast.makeText(ctx, "מצב מחויבות פעיל: אי אפשר לסיים מוקדם", Toast.LENGTH_LONG).show()
        }
        return
    }
    ToolPage("סשני מיקוד", "בזמן הסשן כל אפליקציה שאינה ברשימה המותרת נחסמת. אפליקציות מערכת, חיוג והמסך הראשי תמיד זמינים.") {
        if (st.phase != FocusPhase.NONE) {
            ToolCard {
                Text(if (st.phase == FocusPhase.WORK) "זמן ריכוז" else "הפסקה", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(clock(st.phaseRemainingMs), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                if (ExtrasStore.focus?.isPomodoro == true) Hint("סבב ${st.round} · בסך הכול נותרו ${clock(st.totalRemainingMs)}") else Hint("הסשן מסתיים בעוד ${clock(st.totalRemainingMs)}")
                Hint("מותרות: ${ExtrasStore.focus?.allowed?.size ?: 0} אפליקציות")
                if (ExtrasStore.commitmentActive()) Hint("מצב מחויבות פעיל: אי אפשר לסיים את הסשן מוקדם.", warn = true)
                else OutlinedButton(onClick = { confirmEnd = true }, modifier = Modifier.fillMaxWidth()) { Text("סיום מוקדם (דורש קוד)") }
            }
        } else {
            var duration by rememberSaveable { mutableIntStateOf(1) }
            var mode by rememberSaveable { mutableIntStateOf(1) }
            val durations = listOf(15, 25, 45, 60, 90, 120)
            val modes = listOf("רציף", "פומודורו 25/5", "פומודורו 50/10")
            ToolCard("משך") { Chips(durations.map { "$it דק׳" }, duration) { duration = it } }
            ToolCard("סגנון") {
                Chips(modes, mode) { mode = it }
                Hint(if (mode == 0) "חסימה רצופה עד סוף הזמן." else "בכל הפסקה החסימה מושהית, ואז חוזרת.")
            }
            ToolCard("אפליקציות מותרות", "רק מה שנבחר כאן יישאר זמין במהלך הסשן.") {
                Text(if (allowed.isEmpty()) "לא נבחרו אפליקציות: הכול חסום." else "${allowed.size} אפליקציות מותרות", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { picking = true }, modifier = Modifier.fillMaxWidth()) { Text("בחירת אפליקציות") }
            }
            Button(onClick = {
                val (w, b) = when (mode) { 1 -> 25 to 5; 2 -> 50 to 10; else -> 0 to 0 }
                ExtrasStore.startFocus(durations[duration], allowed, w, b)
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("התחל מיקוד") }
            Hint("הסשן ממשיך גם אם המכשיר מופעל מחדש, והוא נמדד בשעון שאי אפשר להזיז.")
        }
    }
}

// ---- commitment ----------------------------------------------------------------------------------------

@Composable
private fun CommitPage() {
    rememberTicker()
    val n = ExtrasStore.now()
    val active = ExtrasStore.commitmentActive()
    var days by rememberSaveable { mutableIntStateOf(1) }
    var sure by rememberSaveable { mutableStateOf(false) }
    val options = listOf(1, 3, 7, 14, 30)
    ToolPage("מצב מחויבות", "נעילת ההגדרות עד זמן שנקבע מראש. אחרי ההפעלה אין דרך לבטל או לקצר, רק להאריך.") {
        if (active) {
            ToolCard("פעיל") {
                Text(Commitment.remainingText(ExtrasStore.commitUntil, n), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Hint("עד שהזמן יסתיים אי אפשר לכבות חסימות, להסיר חסימות, להשהות, לבטל הגנה עצמית או לאשר הסרת התקנה.")
            }
        }
        ToolCard(if (active) "הארכה" else "הפעלה") {
            Chips(options.map { if (it == 1) "יום" else "$it ימים" }, days) { days = it }
            Hint("המקסימום ${Commitment.MAX_DAYS} ימים. הזמן נמדד בשעון שאי אפשר להזיז, גם אחרי הפעלה מחדש.")
            if (!active) {
                Row(Modifier.fillMaxWidth().clickable { sure = !sure }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sure, onCheckedChange = { sure = it })
                    Text("אני מבין שאי אפשר לבטל את המצב הזה לפני הזמן", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Button(onClick = { ExtrasStore.commitFor(options[days]); sure = false }, enabled = active || sure, modifier = Modifier.fillMaxWidth()) {
                Text(if (active) "האריך" else "הפעל מצב מחויבות")
            }
        }
        Hint("הגבלה: הסרה של מגן מהמכשיר דרך הגדרות Android היא יכולת של המערכת. הגנה עצמית מקשה על כך אך לא מבטלת אותה לגמרי.")
    }
}

// ---- web -----------------------------------------------------------------------------------------------

@Composable
private fun WebPage() {
    val ctx = LocalContext.current
    var domain by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    ToolPage("חסימת אתרים", "מגן קוראת את שורת הכתובת בדפדפן, ובאתר חסום סוגרת את הדף.") {
        ToolCard {
            SwitchRow("סינון אתרים פעיל", ExtrasStore.webEnabled) { ExtrasStore.setWebEnabled(it) }
            Hint("עובד עם Chrome, Firefox, Samsung Internet, Edge, Brave, Opera ו־DuckDuckGo. דורש שירות נגישות פעיל.")
        }
        ToolCard("קטגוריות") {
            WebFilter.Category.values().forEach { c ->
                SwitchRow(c.title, c.name in ExtrasStore.webCategories) { ExtrasStore.setCategory(c.name, it) }
            }
        }
        ToolCard("אתרים שלי") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox("כתובת (example.com)", domain, { domain = it; bad = false }, Modifier.weight(1f), error = bad)
                Button(onClick = { if (ExtrasStore.addDomain(domain)) domain = "" else bad = true }) { Text("הוסף") }
            }
            if (bad) Hint("הכתובת לא נראית תקינה.", warn = true)
            ExtrasStore.webDomains.sorted().forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(d, Modifier.weight(1f))
                    IconButton(onClick = { ExtrasStore.removeDomain(d) }) { Icon(Icons.Outlined.Close, "הסרה") }
                }
            }
            if (ExtrasStore.webDomains.isEmpty()) Hint("אין אתרים ברשימה.")
        }
        ToolCard("חיפוש בטוח וסינון DNS", "ספקי DNS משפחתיים מפעילים חיפוש בטוח בגוגל, Bing ויוטיוב ומסננים אתרים לכל האפליקציות, לא רק לדפדפן.") {
            val cr = ctx.contentResolver
            val mode = runCatching { Settings.Global.getString(cr, "private_dns_mode") }.getOrNull()
            val spec = runCatching { Settings.Global.getString(cr, "private_dns_specifier") }.getOrNull()
            val ok = WebFilter.isFilteringDns(mode, spec)
            Text(if (ok) "DNS מסנן פעיל: $spec" else "DNS מסנן לא מוגדר במכשיר", fontWeight = FontWeight.Medium, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
            WebFilter.DNS_PRESETS.forEach { d ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(d.title, style = MaterialTheme.typography.bodyMedium)
                        Text(d.host, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    TextButton(onClick = {
                        ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText("dns", d.host))
                        Toast.makeText(ctx, "הועתק", Toast.LENGTH_SHORT).show()
                    }) { Text("העתק") }
                }
            }
            OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }, modifier = Modifier.fillMaxWidth()) { Text("פתיחת הגדרות רשת (DNS פרטי)") }
            Hint("במכשיר: הגדרות ← רשת ← DNS פרטי ← שם מארח של ספק DNS, והדבק את הכתובת שהעתקת.")
            SwitchRow("שמור על ה־DNS: סגור את דף ההגדרה", ExtrasStore.dnsGuard) { ExtrasStore.setDnsGuard(it) }
            Hint("בהפעלה, מגן חוסמת את דף ה־DNS הפרטי כדי שלא ניתן יהיה לכבות את הסינון משם. הגדר את ה־DNS קודם.")
        }
    }
}

// ---- places --------------------------------------------------------------------------------------------

@android.annotation.SuppressLint("MissingPermission")
@Composable
private fun PlacesPage() {
    val ctx = LocalContext.current
    var pickingFor by remember { mutableStateOf<String?>(null) }
    var draftAllowed by remember { mutableStateOf<Set<String>>(emptySet()) }
    val pf = pickingFor
    if (pf != null) {
        AppPicker("אפליקציות ($pf)", draftAllowed) { sel ->
            val old = ExtrasStore.placeRules.firstOrNull { it.placeName == pf }
            ExtrasStore.saveRule(PlaceRule(pf, old?.blockAllExceptAllowed ?: true, if (old?.blockAllExceptAllowed == false) emptySet() else sel, if (old?.blockAllExceptAllowed == false) sel else emptySet()))
            pickingFor = null
        }
        return
    }
    var perm by remember { mutableIntStateOf(0) }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { perm++ }
    val has = remember(perm) { ExtrasRuntime.hasLocationPermission(ctx) }
    var name by rememberSaveable { mutableStateOf("") }
    var lat by rememberSaveable { mutableStateOf("") }
    var lon by rememberSaveable { mutableStateOf("") }
    var radius by rememberSaveable { mutableIntStateOf(1) }
    val radii = listOf(50, 100, 200, 500)
    rememberTicker()
    ToolPage("תנאים לפי מקום", "מגדירים מקומות (בית, עבודה, בית ספר), ולכל מקום כלל חסימה שחל רק כשאתה שם.") {
        if (!has) {
            ToolCard("נדרשת הרשאת מיקום") {
                Hint("המיקום נקרא רק במכשיר ולא נשלח לשום מקום. כדי שהכללים יעבדו גם כשהאפליקציה סגורה יש לבחור \"תמיד\" בהרשאת המיקום.")
                Button(onClick = { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }, modifier = Modifier.fillMaxWidth()) { Text("אישור הרשאת מיקום") }
            }
        } else {
            ToolCard("הרשאה") {
                Hint("ההרשאה אושרה. כדי שהכללים יעבדו כשהאפליקציה לא בחזית, בחר בהרשאה \"תמיד\" בהגדרות האפליקציה.")
                OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) } }, modifier = Modifier.fillMaxWidth()) { Text("הגדרות ההרשאה") }
            }
        }
        val here = ExtrasRuntime.currentPlaceNames()
        ExtrasStore.places.forEach { p ->
            val rule = ExtrasStore.placeRules.firstOrNull { it.placeName == p.name }
            ToolCard(p.name + if (p.name in here) "  ·  אתה כאן עכשיו" else "") {
                Hint("רדיוס ${p.radiusM} מטר")
                if (rule == null) Hint("אין כלל למקום הזה.")
                else {
                    Chips(listOf("חסום הכול חוץ מרשימה", "חסום רק רשימה"), if (rule.blockAllExceptAllowed) 0 else 1) { i ->
                        val all = i == 0
                        ExtrasStore.saveRule(PlaceRule(p.name, all, if (all) rule.allowed else emptySet(), if (all) emptySet() else rule.blocked))
                    }
                    Hint(if (rule.blockAllExceptAllowed) "מותרות: ${rule.allowed.size}" else "חסומות: ${rule.blocked.size}")
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        draftAllowed = rule?.let { if (it.blockAllExceptAllowed) it.allowed else it.blocked } ?: emptySet()
                        pickingFor = p.name
                    }) { Text(if (rule == null) "הגדר כלל" else "ערוך אפליקציות") }
                    TextButton(onClick = { ExtrasStore.removePlace(p.name) }) { Text("מחק מקום") }
                }
            }
        }
        ToolCard("מקום חדש") {
            TextBox("שם המקום", name, { name = it }, Modifier.fillMaxWidth())
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextBox("קו רוחב", lat, { lat = it }, Modifier.weight(1f))
                TextBox("קו אורך", lon, { lon = it }, Modifier.weight(1f))
            }
            OutlinedButton(enabled = has, onClick = {
                val lm = ctx.getSystemService(android.location.LocationManager::class.java)
                val l = listOf("gps", "network", "passive").mapNotNull { pr -> runCatching { lm.getLastKnownLocation(pr) }.getOrNull() }.maxByOrNull { it.time }
                if (l == null) Toast.makeText(ctx, "המיקום עדיין לא זמין. נסה שוב בעוד רגע, או הזן ידנית.", Toast.LENGTH_LONG).show()
                else { lat = "%.6f".format(l.latitude); lon = "%.6f".format(l.longitude) }
            }, modifier = Modifier.fillMaxWidth()) { Text("השתמש במיקום הנוכחי") }
            Chips(radii.map { "$it מ׳" }, radius) { radius = it }
            Button(
                enabled = name.isNotBlank() && lat.toDoubleOrNull() != null && lon.toDoubleOrNull() != null,
                onClick = { ExtrasStore.savePlace(Place(name.trim(), lat.toDouble(), lon.toDouble(), radii[radius])); name = ""; lat = ""; lon = "" },
                modifier = Modifier.fillMaxWidth(),
            ) { Text("שמור מקום") }
        }
        Hint("הדיוק תלוי במכשיר ובקליטה. כשהמיקום לא ידוע, כלל המקום אינו חל.")
    }
}

// ---- NFC key -------------------------------------------------------------------------------------------

/** While shown, listens for an NFC tag and passes its id to [onTag]. Does nothing without NFC. */
@Composable
fun NfcKeyEffect(enabled: Boolean = true, onTag: (ByteArray) -> Unit) {
    val ctx = LocalContext.current
    val current by androidx.compose.runtime.rememberUpdatedState(onTag)
    DisposableEffect(enabled) {
        val act = Bio.activity(ctx)
        val adapter = runCatching { NfcAdapter.getDefaultAdapter(ctx) }.getOrNull()
        if (!enabled || act == null || adapter == null || !adapter.isEnabled) return@DisposableEffect onDispose { }
        val cb = NfcAdapter.ReaderCallback { tag: Tag -> act.runOnUiThread { current(tag.id) } }
        runCatching { adapter.enableReaderMode(act, cb, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V or NfcAdapter.FLAG_READER_NO_PLATFORM_SOUNDS, null) }
        onDispose { runCatching { adapter.disableReaderMode(act) } }
    }
}

@Composable
private fun KeyPage() {
    val ctx = LocalContext.current
    val adapter = remember { runCatching { NfcAdapter.getDefaultAdapter(ctx) }.getOrNull() }
    var pairing by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<String?>(null) }
    NfcKeyEffect(enabled = true) { id ->
        if (pairing) { ExtrasStore.pairKey(id); pairing = false; testResult = "התג נשמר" }
        else if (ExtrasStore.keyHash != null) testResult = if (ExtrasStore.keyMatches(id)) "זה המפתח הנכון" else "תג אחר: לא המפתח"
    }
    ToolPage("מפתח פיזי (NFC)", "כל תג NFC (מדבקה, מחזיק מפתחות, כרטיס) יכול לשמש כמפתח. כל מקום שמבקש קוד יקבל גם את התג.") {
        when {
            adapter == null -> ToolCard { Hint("במכשיר הזה אין NFC.", warn = true) }
            !adapter.isEnabled -> ToolCard("NFC כבוי") {
                Button(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } }, modifier = Modifier.fillMaxWidth()) { Text("הפעלת NFC") }
            }
            else -> ToolCard(if (ExtrasStore.keyHash != null) "יש מפתח מוגדר" else "אין מפתח") {
                Text(if (pairing) "הצמד את התג לגב המכשיר…" else "אפשר לתת את התג לאדם אחר: אז אי אפשר להסיר חסימות בלעדיו.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { pairing = true; testResult = null }, modifier = Modifier.fillMaxWidth()) { Text(if (ExtrasStore.keyHash != null) "החלף תג" else "הצמד תג והגדר") }
                if (ExtrasStore.keyHash != null) {
                    if (ExtrasStore.commitmentActive()) Hint("מצב מחויבות פעיל: אי אפשר להסיר את המפתח.", warn = true)
                    else TextButton(onClick = { ExtrasStore.forgetKey() }) { Text("הסר מפתח") }
                }
                if (testResult != null) Text(testResult!!, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Hint("בדיקה: הצמד תג בזמן שהמסך הזה פתוח.")
            }
        }
        ToolCard("קוד QR") { Hint("סריקת QR דורשת רכיב מצלמה נוסף ולכן אינה כלולה בגרסה הזו. NFC זמין עכשיו.") }
    }
}

// ---- partner -------------------------------------------------------------------------------------------

@Composable
private fun PartnerPage() {
    val ctx = LocalContext.current
    var name by rememberSaveable { mutableStateOf(ExtrasStore.partnerName) }
    var phone by rememberSaveable { mutableStateOf(ExtrasStore.partnerPhone) }
    var alerts by rememberSaveable { mutableStateOf(ExtrasStore.partnerAlerts) }
    var perm by remember { mutableIntStateOf(0) }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { perm++ }
    val smsOk = remember(perm) { ExtrasRuntime.hasSmsPermission(ctx) }
    ToolPage("שותף אחריות", "אדם שמקבל התראות כשמשהו משתנה, ושרק הוא יכול לאשר \"עוד זמן\".") {
        ToolCard("פרטי השותף") {
            TextBox("שם", name, { name = it }, Modifier.fillMaxWidth())
            TextBox("טלפון", phone, { phone = it }, Modifier.fillMaxWidth())
            SwitchRow("שלח לשותף הודעה כשהגנה משתנה", alerts) { alerts = it }
            if (alerts && !smsOk) {
                Hint("שליחת הודעות דורשת הרשאת SMS. ההודעות נשלחות מהמספר שלך ועשויות להיחשב לפי חבילת הסלולר.", warn = true)
                OutlinedButton(onClick = { askSms.launch(Manifest.permission.SEND_SMS) }, modifier = Modifier.fillMaxWidth()) { Text("אישור הרשאת SMS") }
            }
            Button(onClick = { ExtrasStore.savePartner(name, phone, alerts); Toast.makeText(ctx, "נשמר", Toast.LENGTH_SHORT).show() }, modifier = Modifier.fillMaxWidth()) { Text("שמירה") }
        }
        ToolCard("צימוד לאישור מרחוק", "קוד צימוד משותף. השותף מזין אותו אצלו (\"אני השותף של מישהו\") ומאשר בקשות בלי שרת ובלי אינטרנט.") {
            if (ExtrasStore.partnerSecret.isBlank()) {
                Button(onClick = { ExtrasStore.newPairingSecret() }, modifier = Modifier.fillMaxWidth()) { Text("צור קוד צימוד") }
            } else {
                Text(ExtrasStore.partnerSecret, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                OutlinedButton(onClick = { ctx.startActivity(ExtrasRuntime.shareIntent("קוד צימוד של מגן: ${ExtrasStore.partnerSecret}\nשמור אותו רק אצלך.")) }, modifier = Modifier.fillMaxWidth()) { Text("שלח לשותף") }
                if (!ExtrasStore.commitmentActive()) TextButton(onClick = { ExtrasStore.forgetPartner(); name = ""; phone = ""; alerts = false }) { Text("הסר שותף וקוד") }
            }
            Hint("שלח את הקוד רק לשותף, ובדרך שבטוחה. מי שיודע אותו יכול לאשר זמן נוסף.")
        }
        ToolCard("דוח") {
            val report = ExtrasRuntime.reportText()
            Text(report, style = MaterialTheme.typography.bodySmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { ctx.startActivity(ExtrasRuntime.shareIntent(report)) }) { Text("שתף") }
                OutlinedButton(enabled = ExtrasStore.partnerPhone.isNotBlank() && smsOk, onClick = {
                    Toast.makeText(ctx, if (ExtrasRuntime.sendSms(ctx, report)) "נשלח" else "השליחה נכשלה", Toast.LENGTH_SHORT).show()
                }) { Text("שלח ב־SMS") }
            }
        }
    }
}

/** The partner's side: turns a request into the answer code. Nothing is stored. */
@Composable
private fun ApprovePage() {
    val ctx = LocalContext.current
    var secret by rememberSaveable { mutableStateOf("") }
    var request by rememberSaveable { mutableStateOf("") }
    val parsed = Accountability.parseRequest(request)
    ToolPage("אני השותף של מישהו", "הדבק את קוד הצימוד שקיבלת ואת בקשת הזמן, וקבל קוד אישור לשלוח בחזרה.") {
        ToolCard {
            TextBox("קוד צימוד", secret, { secret = it }, Modifier.fillMaxWidth())
            TextBox("הבקשה שהתקבלה", request, { request = it }, Modifier.fillMaxWidth())
            if (parsed != null && secret.replace("-", "").length >= 8) {
                Text("בקשה: ${parsed.minutes} דקות נוספות", fontWeight = FontWeight.Medium)
                Text(Accountability.answer(secret, parsed.nonce, parsed.minutes), style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
                OutlinedButton(onClick = { ctx.startActivity(ExtrasRuntime.shareIntent("קוד אישור: ${Accountability.answer(secret, parsed.nonce, parsed.minutes)}")) }, modifier = Modifier.fillMaxWidth()) { Text("שלח את הקוד") }
                Hint("אשר רק אם אתה בטוח שמי שביקש באמת צריך את הזמן. הקוד תקף לבקשה הזו בלבד, ופעם אחת.")
            } else Hint("ממתין לבקשה תקינה.")
        }
    }
}

// ---- more time (shown on the blocked screen) -------------------------------------------------------------

@Composable
fun MoreTimeSection(pkg: String, onGranted: () -> Unit) {
    if (ExtrasStore.partnerSecret.isBlank()) return
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(if (ExtrasStore.pendingRequest()?.third == pkg) 1 else 0) }
    var minutes by remember { mutableIntStateOf(1) }
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf(false) }
    val options = listOf(10, 15, 30, 60)
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
        when (step) {
            0 -> {
                TextButton(onClick = { step = 2 }) { Text("בקש עוד זמן מהשותף") }
            }
            2 -> {
                Chips(options.map { "$it דק׳" }, minutes) { minutes = it }
                Button(onClick = {
                    val mins = options[minutes]
                    val nonce = ExtrasStore.createRequest(pkg, mins)
                    val label = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                    val text = Accountability.requestText(Accountability.Request(nonce, label, mins))
                    if (!(ExtrasStore.partnerPhone.isNotBlank() && ExtrasRuntime.sendSms(ctx, text))) ctx.startActivity(ExtrasRuntime.shareIntent(text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    step = 1
                }) { Text("שלח בקשה") }
            }
            else -> {
                Text("הזן את קוד האישור שקיבלת מהשותף", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                TextBox("קוד אישור", code, { code = it.filter { c -> c.isDigit() }.take(6); wrong = false }, Modifier.fillMaxWidth(), error = wrong)
                Button(enabled = code.length == 6, onClick = { if (ExtrasStore.applyAnswer(code)) onGranted() else wrong = true }) { Text("אישור") }
                TextButton(onClick = { step = 2 }) { Text("שלח בקשה חדשה") }
            }
        }
    }
}

/** On the home screen: shows a running focus session or commitment mode and opens the tools page. */
@Composable
fun ActiveToolsBanner() {
    rememberTicker()
    val n = ExtrasStore.now()
    val fs = Focus.state(ExtrasStore.focus, n)
    val lines = ArrayList<String>()
    if (fs.phase != FocusPhase.NONE) lines += (if (fs.phase == FocusPhase.WORK) "מיקוד פעיל" else "הפסקה") + " · " + clock(fs.phaseRemainingMs)
    if (ExtrasStore.commitmentActive()) lines += "מצב מחויבות · " + Commitment.remainingText(ExtrasStore.commitUntil, n)
    if (lines.isEmpty()) return
    Surface(onClick = { Session.route = "tools" }, modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.secondaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            lines.forEach { Text(it, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSecondaryContainer) }
        }
    }
}
