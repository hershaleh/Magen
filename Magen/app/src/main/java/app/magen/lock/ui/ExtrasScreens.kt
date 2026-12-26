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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import app.magen.lock.AppSuspender
import app.magen.lock.Bio
import app.magen.lock.ExtrasRuntime
import app.magen.lock.ExtrasStore
import app.magen.lock.ParentKeys
import app.magen.lock.Store
import app.magen.lock.core.Commitment
import app.magen.lock.core.Focus
import app.magen.lock.core.FocusPhase
import app.magen.lock.core.Accountability
import app.magen.lock.core.Pairing
import app.magen.lock.core.Redeem
import app.magen.lock.core.Place
import app.magen.lock.core.PlaceRule
import app.magen.lock.core.WebFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

// ---- shared pieces ---------------------------------------------------------------------------------

@Composable
private fun ToolPage(title: String, subtitle: String? = null, guide: String? = null, guideLabel: String = "מדריך לכלי הזה", content: @Composable () -> Unit) {
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Column(Modifier.padding(horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            if (subtitle != null) Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        content()
        // Each tool carries its own guide, so the general tools list stays clean.
        if (guide != null) GuideLink(guide, guideLabel)
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun ToolCard(title: String? = null, note: String? = null, content: @Composable () -> Unit) {
    FlatSection(title, note) { Column(verticalArrangement = Arrangement.spacedBy(10.dp)) { content() } }
}

@Composable
private fun Hint(text: String, warn: Boolean = false) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = if (warn) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
private fun Chips(options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    ChoiceDropdown(options, selected, onSelect, Modifier.fillMaxWidth())
}

@Composable
private fun ToolRow(icon: androidx.compose.ui.graphics.vector.ImageVector, title: String, summary: String, status: String?, onClick: () -> Unit) {
    FlatRow(icon, title, summary, status, onClick = onClick)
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
                    else -> PartnerPage()
                }
            }
        }
        return
    }
    Column(Modifier.fillMaxSize()) {
    BackBar(onBack = onExit)
    Box(Modifier.weight(1f)) {
    ToolPage("כלים מתקדמים", "כלים נוספים לריכוז ולהגנה. כל אחד נפתח בעמוד משלו.") {
        val n = ExtrasStore.now()
        val fs = Focus.state(ExtrasStore.focus, n)
        FlatSection(null) {
            ToolRow(Icons.Outlined.Timer, "מיקוד", "רק האפליקציות שבחרת נשארות פתוחות, לזמן קצוב.", if (fs.phase != FocusPhase.NONE) "פעיל · ${clock(fs.totalRemainingMs)}" else null) { page = "focus" }
            ToolRow(Icons.Outlined.Lock, "מצב מחויבות", "ההגדרות ננעלות לכמה ימים, בלי דרך חזרה.", if (ExtrasStore.commitmentActive()) "פעיל · ${Commitment.remainingText(ExtrasStore.commitUntil, n)}" else null) { page = "commit" }
            ToolRow(Icons.Outlined.Language, "חסימת אתרים", "חסימת אתרים בדפדפן.", if (ExtrasStore.webEnabled) "פעיל" else null) { page = "web" }
            ToolRow(Icons.Outlined.Place, "חסימה לפי מקום", "כלל שחל רק כשאתה במקום מסוים, כמו עבודה.", if (ExtrasStore.placeRules.isNotEmpty()) "${ExtrasStore.placeRules.size} כללים" else null) { page = "places" }
            ToolRow(Icons.Outlined.Contactless, "מפתח NFC", "תג שאפשר להשאיר אצל מישהו אחר, במקום הקוד.", if (ExtrasStore.keyHash != null) "מוגדר" else null) { page = "key" }
            ToolRow(Icons.Outlined.Favorite, "שותף אחריות", "אדם שמקבל עדכונים ומאשר בקשות לעוד זמן.", if (ExtrasStore.partnerPhone.isNotBlank() || ExtrasStore.partnerSecret.isNotBlank()) "מוגדר" else null) { page = "partner" }
        }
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
        PinGate(title = "סיום מיקוד", subtitle = "הזן קוד כדי לסיים את המיקוד", onCancel = { confirmEnd = false }) {
            confirmEnd = false
            if (!ExtrasStore.stopFocus()) Toast.makeText(ctx, "מצב מחויבות פעיל: אי אפשר לסיים מוקדם", Toast.LENGTH_LONG).show()
        }
        return
    }
    ToolPage("מיקוד", "בזמן המיקוד רק האפליקציות שבחרת נשארות פתוחות. הטלפון והמסך הראשי תמיד זמינים.", guide = "focus") {
        if (st.phase != FocusPhase.NONE) {
            ToolCard {
                Text(if (st.phase == FocusPhase.WORK) "זמן מיקוד" else "הפסקה", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                Text(clock(st.phaseRemainingMs), style = MaterialTheme.typography.displayMedium, fontWeight = FontWeight.Bold)
                if (ExtrasStore.focus?.isPomodoro == true) Hint("סבב ${st.round} · נותרו ${clock(st.totalRemainingMs)} בסך הכול") else Hint("המיקוד מסתיים בעוד ${clock(st.totalRemainingMs)}")
                Hint("מותרות: ${ExtrasStore.focus?.allowed?.size ?: 0} אפליקציות")
                if (ExtrasStore.commitmentActive()) Hint("מצב מחויבות פעיל: אי אפשר לסיים את המיקוד מוקדם.", warn = true)
                else OutlinedButton(onClick = { confirmEnd = true }) { Text("סיום מוקדם (דורש קוד)") }
            }
        } else {
            var duration by rememberSaveable { mutableIntStateOf(1) }
            var mode by rememberSaveable { mutableIntStateOf(1) }
            val durations = listOf(15, 25, 45, 60, 90, 120)
            val modes = listOf("רצוף, בלי הפסקות", "25 דקות עבודה, 5 הפסקה", "50 דקות עבודה, 10 הפסקה")
            ToolCard("משך") { Chips(durations.map { "$it דק׳" }, duration) { duration = it } }
            ToolCard("סוג") {
                Chips(modes, mode) { mode = it }
                Hint(if (mode == 0) "האפליקציות האחרות חסומות עד סוף הזמן." else "בהפסקה החסימה מושהית, ואחר כך חוזרת.")
            }
            ToolCard("אפליקציות מותרות", "רק אלה יישארו זמינות בזמן המיקוד.") {
                Text(if (allowed.isEmpty()) "לא נבחרו אפליקציות: הכול חסום." else "${allowed.size} אפליקציות מותרות", style = MaterialTheme.typography.bodyMedium)
                OutlinedButton(onClick = { picking = true }) { Text("בחירת אפליקציות") }
            }
            Button(onClick = {
                val (w, b) = when (mode) { 1 -> 25 to 5; 2 -> 50 to 10; else -> 0 to 0 }
                ExtrasStore.startFocus(durations[duration], allowed, w, b)
            }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("התחל מיקוד") }
            Hint("המיקוד ממשיך גם אחרי הפעלה מחדש של המכשיר, ואי אפשר לקצר אותו בשינוי השעה.")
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
    ToolPage("מצב מחויבות", "ההגדרות ננעלות לתקופה שבחרת. אחרי ההפעלה אי אפשר לבטל או לקצר, רק להאריך.", guide = "focus") {
        if (active) {
            ToolCard("פעיל") {
                Text(Commitment.remainingText(ExtrasStore.commitUntil, n), style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Hint("בזמן הזה אי אפשר לכבות או להשהות חסימות, להסיר חסימות או לבטל את הגנת מגן.")
            }
        }
        ToolCard(if (active) "הארכה" else "הפעלה") {
            Chips(options.map { if (it == 1) "יום" else "$it ימים" }, days) { days = it }
            Hint("עד ${Commitment.MAX_DAYS} ימים. אי אפשר לקצר בשינוי השעה.")
            if (!active) {
                Row(Modifier.fillMaxWidth().clickable { sure = !sure }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = sure, onCheckedChange = { sure = it })
                    Text("אני מבין שאי אפשר לבטל לפני הזמן", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                }
            }
            Button(onClick = { ExtrasStore.commitFor(options[days]); sure = false }, enabled = active || sure) {
                Text(if (active) "האריך" else "הפעל מצב מחויבות")
            }
        }
        Hint("שים לב: אנדרואיד עצמה עדיין מאפשרת להסיר אפליקציה. ההגנה העצמית של מגן מקשה על כך, אך לא מבטלת את האפשרות.")
    }
}

// ---- web -----------------------------------------------------------------------------------------------

@Composable
private fun WebPage() {
    val ctx = LocalContext.current
    var domain by rememberSaveable { mutableStateOf("") }
    var bad by remember { mutableStateOf(false) }
    ToolPage("חסימת אתרים", "כשנכנסים לאתר חסום, מגן סוגרת את הדף.", guide = "advanced") {
        ToolCard {
            SwitchRow("סינון אתרים פעיל", ExtrasStore.webEnabled) { ExtrasStore.setWebEnabled(it) }
            Hint("פועל בדפדפנים נפוצים, כמו Chrome, Firefox ו־Edge. דורש שירות נגישות פעיל.")
        }
        ToolCard("קטגוריות") {
            WebFilter.Category.values().forEach { c ->
                SwitchRow(c.title, c.name in ExtrasStore.webCategories) { ExtrasStore.setCategory(c.name, it) }
            }
        }
        ToolCard("אתרים נוספים לחסימה") {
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
        NetworkFilterCard()
        ToolCard("חיפוש בטוח (מתקדם)", "ספק DNS משפחתי מסנן אתרים ומפעיל חיפוש בטוח בכל האפליקציות, לא רק בדפדפן.") {
            val cr = ctx.contentResolver
            val mode = runCatching { Settings.Global.getString(cr, "private_dns_mode") }.getOrNull()
            val spec = runCatching { Settings.Global.getString(cr, "private_dns_specifier") }.getOrNull()
            val ok = WebFilter.isFilteringDns(mode, spec)
            Text(if (ok) "DNS מסנן פעיל: $spec" else "סינון DNS לא מוגדר", fontWeight = FontWeight.Medium, color = if (ok) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error)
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
            OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_WIRELESS_SETTINGS)) } }) { Text("פתיחת הגדרות הרשת") }
            Hint("איך מגדירים: הגדרות ← רשת ← DNS פרטי ← הדבקת הכתובת שהועתקה.")
            SwitchRow("מנע שינוי של ה־DNS", ExtrasStore.dnsGuard) { ExtrasStore.setDnsGuard(it) }
            Hint("מגן תחסום את דף ההגדרה, כדי שלא ניתן יהיה לכבות את הסינון. כדאי להגדיר DNS קודם.")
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
    ToolPage("חסימה לפי מקום", "מגדירים מקום (בית, עבודה, בית ספר) וכלל חסימה שחל רק כשאתה שם.", guide = "advanced") {
        if (!has) {
            ToolCard("נדרשת הרשאת מיקום") {
                Hint("המיקום נשאר במכשיר ולא נשלח לשום מקום. כדי שהכללים יעבדו כשהאפליקציה סגורה, בחר \"תמיד\" בהרשאה.")
                Button(onClick = { ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)) }) { Text("אישור הרשאת מיקום") }
            }
        } else {
            ToolCard("הרשאה") {
                Hint("ההרשאה אושרה. כדי שהכללים יעבדו כשהאפליקציה סגורה, בחר \"תמיד\".")
                OutlinedButton(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}"))) } }) { Text("הגדרות ההרשאה") }
            }
        }
        val here = ExtrasRuntime.currentPlaceNames()
        ExtrasStore.places.forEach { p ->
            val rule = ExtrasStore.placeRules.firstOrNull { it.placeName == p.name }
            ToolCard(p.name + if (p.name in here) "  ·  אתה כאן עכשיו" else "") {
                Hint("רדיוס ${p.radiusM} מטר")
                if (rule == null) Hint("אין כלל למקום הזה.")
                else {
                    Chips(listOf("חסום הכול חוץ מהרשימה", "חסום רק את הרשימה"), if (rule.blockAllExceptAllowed) 0 else 1) { i ->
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
            var manual by rememberSaveable { mutableStateOf(false) }
            if (manual || lat.isNotBlank() || lon.isNotBlank()) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextBox("קו רוחב", lat, { lat = it }, Modifier.weight(1f))
                    TextBox("קו אורך", lon, { lon = it }, Modifier.weight(1f))
                }
            } else TextButton(onClick = { manual = true }) { Text("הזנת קואורדינטות ידנית") }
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
        Hint("הדיוק תלוי בקליטה. כשהמיקום לא ידוע, הכלל אינו חל.")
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
    ToolPage("מפתח NFC", "כל תג NFC (מדבקה, מחזיק מפתחות או כרטיס) יכול לשמש במקום הקוד.", guide = "advanced") {
        when {
            adapter == null -> ToolCard { Hint("במכשיר הזה אין NFC.", warn = true) }
            !adapter.isEnabled -> ToolCard("NFC כבוי") {
                Button(onClick = { runCatching { ctx.startActivity(Intent(Settings.ACTION_NFC_SETTINGS)) } }) { Text("הפעלת NFC") }
            }
            else -> ToolCard(if (ExtrasStore.keyHash != null) "יש מפתח מוגדר" else "אין מפתח") {
                Text(if (pairing) "הצמד את התג לגב המכשיר…" else "כדאי להשאיר את התג אצל אדם אחר: בלעדיו אי אפשר להסיר חסימות.", style = MaterialTheme.typography.bodyMedium)
                Button(onClick = { pairing = true; testResult = null }) { Text(if (ExtrasStore.keyHash != null) "החלף תג" else "הצמד תג והגדר") }
                if (ExtrasStore.keyHash != null) {
                    if (ExtrasStore.commitmentActive()) Hint("מצב מחויבות פעיל: אי אפשר להסיר את המפתח.", warn = true)
                    else TextButton(onClick = { ExtrasStore.forgetKey() }) { Text("הסר מפתח") }
                }
                if (testResult != null) Text(testResult!!, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                Hint("לבדיקה: הצמד תג כשהמסך הזה פתוח.")
            }
        }
        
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
    var showApprove by rememberSaveable { mutableStateOf(false) }
    var showReport by rememberSaveable { mutableStateOf(false) }
    val askSms = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { perm++ }
    val smsOk = remember(perm) { ExtrasRuntime.hasSmsPermission(ctx) }
    val changed = name != ExtrasStore.partnerName || phone != ExtrasStore.partnerPhone || alerts != ExtrasStore.partnerAlerts
    var saved by remember { mutableIntStateOf(0) }
        ToolPage("שותף אחריות", "אדם שמקבל עדכון כשההגנה משתנה, ורק הוא יכול לאשר \"עוד זמן\".", guide = "advanced") {
        // 1. who the partner is
        ToolCard("1 · מי השותף שלי") {
            TextBox("שם", name, { name = it }, Modifier.fillMaxWidth())
            TextBox("טלפון", phone, { phone = it }, Modifier.fillMaxWidth())
            SwitchRow("עדכן אותו כשההגנה משתנה", alerts) { alerts = it }
            if (alerts && !smsOk) {
                Hint("שליחת הודעות דורשת הרשאת SMS. ההודעות יוצאות מהמספר שלך, ועלולות להיות בתשלום לפי החבילה.", warn = true)
                TonalButton("אישור הרשאת SMS", { askSms.launch(Manifest.permission.SEND_SMS) })
            }
            if (changed) TonalButton("שמירה", {
                ExtrasStore.savePartner(name, phone, alerts)
                saved++
                Toast.makeText(ctx, "נשמר", Toast.LENGTH_SHORT).show()
            })
        }
        // 2. pairing with the partner's PUBLIC key
        ToolCard("2 · צימוד עם השותף", "השותף יוצר אצלו קוד צימוד ציבורי ושולח לך. הקוד אינו סוד, והמפתח שחותם על אישורים נשאר רק אצל השותף.") {
            var pairText by rememberSaveable { mutableStateOf("") }
            var pairError by remember { mutableStateOf(false) }
            var candidate by remember { mutableStateOf<String?>(null) }
            if (ExtrasStore.partnerKey.isNotBlank()) {
                Text("מצומד (מזהה ${ExtrasStore.pairingId()}). קוד אימות: ${Pairing.sas(ExtrasStore.partnerKey)}", style = MaterialTheme.typography.bodyMedium)
                Hint("אפשר להשוות את קוד האימות למה שמוצג אצל השותף, כדי לוודא שהמפתח שלו הוא זה שאצלך.")
            } else if (ExtrasStore.partnerSecret.isNotBlank()) {
                Text("צימוד ישן (סוד משותף). מומלץ לשדרג למפתח ציבורי: השותף יוצר \"שדרוג צימוד\" ומוסיפים אותו כאן.", style = MaterialTheme.typography.bodyMedium)
            }
            val upgrading = ExtrasStore.partnerSecret.isNotBlank()
            if (candidate != null) {
                // Pairing is not stored yet. It completes only when the person confirms that this code is the one on the partner's screen.
                val c = candidate!!
                Text("קוד אימות: ${Pairing.sas(c)}", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Hint("הצג את הקוד הזה ליד הקוד שעל מסך השותף. רק אם הם זהים לחלוטין אשר. אם הם שונים, בטל: מישהו החליף את המפתח.")
                TonalButton("הקוד זהה אצל השותף, צמד", {
                    val ok = ExtrasStore.pairWithPublicKey(c, Pairing.sas(c)); pairError = !ok
                    if (ok) { candidate = null; pairText = ""; saved++ }
                })
                TextAction("בטל", { candidate = null; pairText = "" })
            } else if (!ExtrasStore.partnerPaired || !ExtrasStore.commitmentActive()) {
                TextBox(if (upgrading) "הדבק קוד שדרוג מהשותף" else "הדבק קוד צימוד מהשותף", pairText, { pairText = it; pairError = false }, Modifier.fillMaxWidth(), error = pairError)
                TonalButton(if (upgrading) "שדרג" else "המשך לאימות", {
                    if (upgrading) { val ok = ExtrasStore.upgradeLegacy(pairText); pairError = !ok; if (ok) { pairText = ""; saved++ } }
                    else { val code = Pairing.parsePair(pairText); pairError = code == null; candidate = code }
                }, enabled = pairText.isNotBlank())
                if (pairError) Hint("הקוד אינו תקין, או שהצימוד לא הושלם.", warn = true)
            }
            if (ExtrasStore.partnerPaired && !ExtrasStore.commitmentActive()) {
                TextAction("הסר שותף וצימוד", { ExtrasStore.forgetPartner(); name = ""; phone = ""; alerts = false; saved++ })
            }
            if (ExtrasStore.partnerPaired && ExtrasStore.commitmentActive()) Hint("בזמן מחויבות אי אפשר להחליף או להסיר צימוד קיים.")
            if (upgrading) Hint("שדרוג מחליף את הסוד המשותף במפתח ציבורי ומוחק את הסוד מהמכשיר הזה.")
        }
        // 3. less common: being someone else's partner, and the report
        FlatSection(null) {
            FlatRow(Icons.Outlined.Favorite, "אני השותף של מישהו", if (showApprove) "לחיצה לסגירה" else "אישור בקשה שקיבלת") { showApprove = !showApprove }
            if (showApprove) Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Hint("צור צימוד לילד, ואשר בקשות. המפתח הפרטי נשאר במכשיר הזה בלבד.")
                PartnerSection()
            }
            FlatRow(Icons.Outlined.Timer, "דוח", if (showReport) "לחיצה לסגירה" else "סיכום שאפשר לשלוח לשותף") { showReport = !showReport }
            if (showReport) Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val report = ExtrasRuntime.reportText()
                Text(report, style = MaterialTheme.typography.bodySmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TonalButton("שתף", { ctx.startActivity(ExtrasRuntime.shareIntent(report)) })
                    TonalButton("שלח ב־SMS", {
                        Toast.makeText(ctx, if (ExtrasRuntime.sendSms(ctx, report)) "נשלח" else "השליחה נכשלה", Toast.LENGTH_SHORT).show()
                    }, enabled = ExtrasStore.partnerPhone.isNotBlank() && smsOk)
                }
            }
        }
    }
}

private fun reasonOf(s: app.magen.lock.core.BlockSource) = app.magen.lock.core.ExtraPolicy.label(s)

/** The partner's side: pairings (keys in this phone's Keystore), approvals, and upgrading an old shared-secret pairing. */
@Composable
private fun PartnerSection() {
    val ctx = LocalContext.current
    var refresh by remember { mutableIntStateOf(0) }
    val keys = remember(refresh) { ParentKeys.list(ctx) }
    var label by rememberSaveable { mutableStateOf("") }
    var created by remember { mutableStateOf<ParentKeys.Entry?>(null) }
    var request by rememberSaveable { mutableStateOf("") }
    var minutesIdx by remember { mutableIntStateOf(1) }
    var approval by remember { mutableStateOf<String?>(null) }
    var failed by remember { mutableStateOf(false) }
    var legacySecret by rememberSaveable { mutableStateOf("") }
    var legacyUpgrade by remember { mutableStateOf<String?>(null) }
    var legacyAnswer by remember { mutableStateOf<String?>(null) }

    // -- new pairing
    TextBox("שם הילד (לזיהוי אצלך)", label, { label = it }, Modifier.fillMaxWidth())
    TonalButton("צור צימוד חדש", { created = ParentKeys.create(ctx, label); label = ""; refresh++ })
    created?.let { e ->
        Text(Pairing.pairText(e.code), style = MaterialTheme.typography.bodySmall)
        TonalButton("שלח לילד", { ctx.startActivity(ExtrasRuntime.shareIntent(Pairing.pairText(e.code))) })
        Hint("הקוד ציבורי: מי שרואה אותו יכול רק לאמת אישורים, לא לתת אותם. הצימוד יושלם רק אחרי שתשווה את קוד האימות למסך של הילד.")
    }
    keys.forEach { e ->
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("${e.label} · ${e.kid}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                TextAction("הסר", { ParentKeys.remove(ctx, e); if (created?.alias == e.alias) created = null; refresh++ })
            }
            Text("קוד אימות: ${e.sas}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            if (!e.confirmed) {
                Hint("ממתין לאימות: בדוק שאותו קוד מוצג בטלפון של הילד, פנים אל פנים. עד אז לא נחתמים אישורים.", warn = true)
                TonalButton("הקוד זהה אצל הילד, אשר צימוד", { ParentKeys.confirm(ctx, e); created = null; refresh++ })
            }
        }
    }

    // -- approve a request
    TextBox("הבקשה שהתקבלה", request, { request = it; approval = null; failed = false }, Modifier.fillMaxWidth())
    val req = Pairing.parseRequest(request)
    val key = req?.let { r -> keys.firstOrNull { it.kid == r.kid && it.confirmed } }
    if (req != null && key != null && req.source in app.magen.lock.core.ExtraPolicy.REQUESTABLE) {
        val appLabel = remember(req.pkg) { runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(req.pkg, 0)).toString() }.getOrNull() }
        Text("${key.label} מבקש/ת: ${appLabel ?: req.pkg} (${req.pkg})", fontWeight = FontWeight.Medium)
        Text("החסימה: ${reasonOf(req.source)}. האישור יחול רק עליה, ולא על חסימות אחרות. התבקשו ${req.minutes} דקות.", style = MaterialTheme.typography.bodySmall)
        val options = Pairing.ALLOWED_MINUTES
        Chips(options.map { "$it דק׳" }, minutesIdx) { minutesIdx = it; approval = null }
        TonalButton("אשר", {
            approval = ParentKeys.approve(ctx, key, req.id, req.pkg, req.source, options[minutesIdx]); failed = approval == null
        })
        approval?.let { a ->
            Text(a, style = MaterialTheme.typography.bodySmall)
            TonalButton("שלח לילד", { ctx.startActivity(ExtrasRuntime.shareIntent(a)) })
            Hint("האישור תקף לבקשה הזו בלבד, פעם אחת, ולחסימה שצוינה בלבד.")
        }
        if (failed) Hint("המפתח של הצימוד הזה כבר לא קיים במכשיר.", warn = true)
    } else if (request.isNotBlank()) {
        Hint(if (req != null && key != null) "לא ניתן לאשר סוג חסימה זה." else "ממתין לבקשה תקינה מצימוד שיצרת במכשיר הזה.", warn = true)
    }

    // -- old shared-secret pairing: upgrade, or answer an old-style request
    FlatRow(Icons.Outlined.Favorite, "צימוד ישן (סוד משותף)", "שדרוג, או מענה לבקשה ישנה") { legacyUpgrade = if (legacyUpgrade == null) "" else null }
    if (legacyUpgrade != null) {
        TextBox("הסוד הישן", legacySecret, { legacySecret = it; legacyUpgrade = ""; legacyAnswer = null }, Modifier.fillMaxWidth())
        if (legacySecret.replace("-", "").length >= 8) {
            TonalButton("צור שדרוג", {
                val e = ParentKeys.create(ctx, "שדרוג", confirmed = true); refresh++
                legacyUpgrade = Pairing.upgradeText(legacySecret, e.code)
            })
            legacyUpgrade?.takeIf { it.isNotBlank() }?.let { u ->
                Text(u, style = MaterialTheme.typography.bodySmall)
                TonalButton("שלח לילד", { ctx.startActivity(ExtrasRuntime.shareIntent(u)) })
            }
            val old = Accountability.parseRequest(request)
            if (old != null) {
                Text("בקשה ישנה: ${old.minutes} דקות", fontWeight = FontWeight.Medium)
                TonalButton("הצג קוד אישור", { legacyAnswer = Accountability.answer(legacySecret, old.nonce, old.minutes) })
                legacyAnswer?.let { Text(it, style = MaterialTheme.typography.displaySmall, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary) }
            }
        }
    }
}

// ---- more time (shown on the blocked screen) -------------------------------------------------------------

@Composable
fun MoreTimeSection(pkg: String, onGranted: () -> Unit) {
    if (!ExtrasStore.partnerPaired) return
    val ctx = LocalContext.current
    // The request names the one blocking rule that stops the app, read from the live rules. When that rule cannot be
    // identified, or another protection also blocks, no request is offered: an approval must never promise more than it does.
    val pending = ExtrasStore.pendingRequest()?.takeIf { it.pkg == pkg }
    val elig = remember(pkg) { app.magen.lock.ExtraEligibility.of(ctx, pkg) }
    val sources = elig.remaining
    val source = elig.source ?: pending?.takeIf { elig.remaining.isNotEmpty() && !elig.otherBlockers }?.source ?: return
    val ctx = LocalContext.current
    var step by remember { mutableIntStateOf(if (pending != null) 1 else 0) }
    var minutes by remember { mutableIntStateOf(1) }
    var code by remember { mutableStateOf("") }
    var wrong by remember { mutableStateOf<Redeem?>(null) }
    val options = Pairing.ALLOWED_MINUTES
    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(top = 12.dp)) {
        when (step) {
            0 -> TextButton(onClick = { step = 2 }) { Text("בקש מהשותף: ${reasonOf(source)}") }
            2 -> {
                Text("הבקשה תהיה לגבי ${reasonOf(source)} בלבד.", style = MaterialTheme.typography.bodySmall, textAlign = TextAlign.Center)
                Chips(options.map { "$it דק׳" }, minutes) { minutes = it }
                Button(onClick = {
                    val p = ExtrasStore.requestMore(pkg, sources, options[minutes])
                    if (p != null) {
                        val label = runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg)
                        val text = if (p.legacy) Accountability.requestText(Accountability.Request(p.id, label, p.minutes))
                        else Pairing.requestText(label, reasonOf(p.source), Pairing.Req(ExtrasStore.pairingId() ?: "", p.id, p.minutes, p.source, pkg))
                        if (!(ExtrasStore.partnerPhone.isNotBlank() && ExtrasRuntime.sendSms(ctx, text))) ctx.startActivity(ExtrasRuntime.shareIntent(text).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        step = 1
                    }
                }) { Text("שלח בקשה") }
            }
            else -> {
                Text("הדבק את האישור שקיבלת מהשותף", style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center)
                TextBox("אישור", code, { code = it; wrong = null }, Modifier.fillMaxWidth(), error = wrong != null)
                wrong?.let { Text(when (it) {
                    Redeem.EXPIRED -> "הבקשה פגה. שלח בקשה חדשה."
                    Redeem.STALE_RULE -> "הכלל השתנה מאז הבקשה. שלח בקשה חדשה."
                    Redeem.USED -> "האישור כבר נוצל."
                    Redeem.WRONG_REQUEST -> "האישור שייך לבקשה אחרת."
                    else -> "האישור אינו תקין."
                }, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error) }
                Button(enabled = code.isNotBlank(), onClick = { val r = ExtrasStore.redeem(code); if (r == Redeem.OK) { runCatching { AppSuspender.sync(ctx, app.magen.lock.Policy.accessibilityOn(ctx), force = true) }; onGranted() } else wrong = r }) { Text("אישור") }
                TextButton(onClick = { step = 2 }) { Text("שלח בקשה חדשה") }
            }
        }
    }
}

/**
 * Apps that Device Owner suspended cannot open, so they can never show their own block screen. This card lists them
 * with the blocking rule and opens Magen's request screen for exactly that app and rule. Nothing is released here.
 */
@Composable
fun SuspendedRequestsCard() {
    if (!ExtrasStore.partnerPaired) return
    val ctx = LocalContext.current
    val tick = rememberTicker()
    val rows = remember(tick, AppSuspender.statuses) {
        AppSuspender.statuses.filter { it.mechanism == app.magen.lock.core.Mechanism.DEVICE_OWNER_SUSPEND && it.blockedByPolicy }
            .mapNotNull { st -> app.magen.lock.ExtraEligibility.of(ctx, st.pkg).source?.let { st.pkg to it } }
    }
    if (rows.isEmpty()) return
    Surface(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("אפליקציות מושהות · אפשר לבקש אישור", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            rows.forEach { (pkg, src) ->
                val label = remember(pkg) { runCatching { ctx.packageManager.getApplicationLabel(ctx.packageManager.getApplicationInfo(pkg, 0)).toString() }.getOrDefault(pkg) }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("$label · ${app.magen.lock.core.ExtraPolicy.label(src)}", Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                    TextAction("בקש אישור", { ctx.startActivity(app.magen.lock.ExtraEligibility.requestIntent(ctx, pkg, src)) })
                }
            }
        }
    }
}

/** On the home screen: shows a running focus session or commitment mode and opens the tools page. */
@Composable
fun ActiveToolsBanner() {
    SuspendedRequestsCard()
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


// ---- local network filter (VPN, DNS only) ------------------------------------------------------------------

@Composable
private fun NetworkFilterCard() {
    val ctx = LocalContext.current
    var snap by remember { mutableStateOf(app.magen.lock.NetRuntime.snapshot()) }
    var wanted by remember { mutableStateOf(app.magen.lock.NetSettings.wanted) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            snap = app.magen.lock.NetRuntime.snapshot()
            kotlinx.coroutines.delay(1000)
        }
    }
    val consent = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()) { r ->
        if (r.resultCode == android.app.Activity.RESULT_OK) app.magen.lock.VpnController.start(ctx) else { app.magen.lock.NetSettings.wanted = false; wanted = false }
    }
    ToolCard("סינון ברמת הרשת (VPN מקומי)", "מסנן שמות אתרים (DNS) בכל האפליקציות לפי אותם כללים. הכול נעשה במכשיר; שום כתובת לא נשלחת או נשמרת.") {
        SwitchRow("הפעל סינון רשת", wanted) { on ->
            wanted = on
            if (!on) app.magen.lock.VpnController.stop(ctx)
            else {
                val i = app.magen.lock.VpnController.consentIntent(ctx)
                if (i != null) consent.launch(i) else app.magen.lock.VpnController.start(ctx)
            }
        }
        SwitchRow("חסום גם שרתי DoH ידועים", app.magen.lock.NetSettings.dohGuard) { app.magen.lock.NetSettings.dohGuard = it }
        val health = app.magen.lock.core.NetStatus.health(snap)
        app.magen.lock.core.NetStatus.describe(snap).forEachIndexed { i, line ->
            Text(line, fontWeight = if (i == 0) FontWeight.Medium else FontWeight.Normal,
                color = if (i == 0 && (health == app.magen.lock.core.NetHealth.FAILED || health == app.magen.lock.core.NetHealth.DEGRADED)) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface)
        }
        Hint("מגבלות:", warn = false)
        app.magen.lock.core.NetStatus.LIMITS.forEach { Hint("• $it") }
        Hint("עצירה אפשרית תמיד, גם מהגדרות הטלפון (VPN). אם הסינון נכשל, מגן משחררת את ה־VPN והאינטרנט ממשיך כרגיל.")
    }
}
