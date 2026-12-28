package app.magen.lock.ui

import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Apps
import androidx.compose.material.icons.outlined.Warning
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.HelpOutline
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.runtime.saveable.rememberSaveable
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import android.app.admin.DevicePolicyManager
import androidx.annotation.StringRes
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.testTag
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Error
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.Button
import androidx.compose.material3.Surface
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.core.app.NotificationManagerCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import app.magen.lock.GuardService
import app.magen.lock.Policy
import app.magen.lock.R
import app.magen.lock.Store

// ---- real protection state (Stage 2) ---------------------------------------------------------
// Everything here is read from Android or from the running service at the moment of the check.
// A saved preference is never reported as "working" on its own.

enum class Sev { OK, INFO, WARN, BAD, UNKNOWN }

/** Where the person can go to fix a problem. Never changes a setting by itself. */
enum class Fix { ACCESSIBILITY, ADMIN, BATTERY, NOTIFICATIONS, STRONG_GUIDE, MORE_TAB }

class Check(
    val key: String,
    val sev: Sev,
    @StringRes val title: Int,
    @StringRes val detail: Int,
    val fix: Fix? = null,
    val args: List<Any> = emptyList(),
)

class Health(val overall: Sev, val checks: List<Check>) {
    /** Warnings and problems (not info or "cannot verify"). */
    val issues: Int get() = checks.count { it.sev == Sev.WARN || it.sev == Sev.BAD }
}

/** True when at least one app, block or Settings rule is selected, i.e. there is something to enforce. */
fun hasAnyRule(): Boolean =
    Store.locked.isNotEmpty() || Store.blockPlay || Store.blockApk ||
        Store.blockedSettings.isNotEmpty() || Store.customKeywords.isNotEmpty()

/**
 * Waits for Android to show the expected Device Owner state. It is checked at once and once more after a
 * moment, because Android may take a short time to update. [done] gets the real answer; it runs on the main thread.
 */
fun verifyOwnership(ctx: Context, expectOwner: Boolean, done: (Boolean) -> Unit) {
    fun ok() = Policy.isOwner(ctx) == expectOwner
    if (ok()) {
        done(true)
    } else {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ done(ok()) }, 1500)
    }
}

/**
 * After a transfer to Magen Keeper: success only when Android no longer lists Magen as Device Owner AND lists
 * Magen Keeper as Device Owner. Checked at once and once more after a moment; [done] runs on the main thread.
 */
fun verifyTransferToKeeper(ctx: Context, done: (Boolean) -> Unit) {
    fun ok() = !Policy.isOwner(ctx) && runCatching {
        ctx.getSystemService(DevicePolicyManager::class.java).isDeviceOwnerApp(app.magen.lock.Keeper.PKG)
    }.getOrDefault(false)
    if (ok()) {
        done(true)
    } else {
        android.os.Handler(android.os.Looper.getMainLooper()).postDelayed({ done(ok()) }, 1500)
    }
}

fun computeHealth(ctx: Context): Health {
    val p = readPerms(ctx)
    // The service object exists only while Android has really started the accessibility service.
    val running = GuardService.instance != null
    val list = ArrayList<Check>()

    list += when {
        running -> Check("acc", Sev.OK, R.string.chk_acc, R.string.chk_acc_ok)
        p.acc -> Check("acc", Sev.BAD, R.string.chk_acc, R.string.chk_acc_stalled, Fix.ACCESSIBILITY)
        else -> Check("acc", Sev.BAD, R.string.chk_acc, R.string.chk_acc_off, Fix.ACCESSIBILITY)
    }

    list += if (p.admin) {
        Check("admin", Sev.OK, R.string.chk_admin, R.string.chk_admin_ok)
    } else {
        Check("admin", Sev.WARN, R.string.chk_admin, R.string.chk_admin_off, Fix.ADMIN)
    }

    // Device Owner comes from Android itself (DevicePolicyManager), not from the saved level.
    list += when {
        p.owner -> Check("owner", Sev.OK, R.string.chk_owner, R.string.chk_owner_ok)
        Store.level == "strong" -> Check("owner", Sev.WARN, R.string.chk_owner, R.string.chk_owner_missing, Fix.STRONG_GUIDE)
        else -> Check("owner", Sev.INFO, R.string.chk_owner, R.string.chk_owner_na)
    }

    val selected = Store.locked.keys
    val installed = selected.count { pkg ->
        try {
            ctx.packageManager.getApplicationInfo(pkg, 0)
            true
        } catch (e: PackageManager.NameNotFoundException) {
            false
        }
    }
    list += when {
        selected.isEmpty() -> Check("apps", Sev.INFO, R.string.chk_apps, R.string.chk_apps_none)
        !running || !Store.hasPin ->
            Check("apps", Sev.BAD, R.string.chk_apps, R.string.chk_apps_missing, Fix.ACCESSIBILITY, listOf(selected.size))
        else -> Check("apps", Sev.OK, R.string.chk_apps, R.string.chk_apps_ok, null, listOf(installed, selected.size))
    }

    list += if (p.battery) {
        Check("battery", Sev.OK, R.string.chk_battery, R.string.chk_battery_ok)
    } else {
        Check("battery", Sev.WARN, R.string.chk_battery, R.string.chk_battery_warn, Fix.BATTERY)
    }

    list += if (runCatching { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }.getOrDefault(true)) {
        Check("notif", Sev.OK, R.string.chk_notif, R.string.chk_notif_ok)
    } else {
        Check("notif", Sev.WARN, R.string.chk_notif, R.string.chk_notif_warn, Fix.NOTIFICATIONS)
    }

    if (Store.uninstallAllowed()) list += Check("pause", Sev.WARN, R.string.chk_pause, R.string.chk_pause_detail)
    if (Policy.staleUninstallBlock(ctx)) {
        list += Check("stale", Sev.WARN, R.string.chk_stale, R.string.chk_stale_detail, Fix.MORE_TAB)
    }

    // Honest about the limits: these cannot be tested from inside the app.
    list += Check("unknown", Sev.UNKNOWN, R.string.chk_unknown, R.string.chk_unknown_detail)

    val overall = when {
        list.any { it.sev == Sev.BAD } -> Sev.BAD
        list.any { it.sev == Sev.WARN } -> Sev.WARN
        else -> Sev.OK
    }
    return Health(overall, list)
}

// ---- UI --------------------------------------------------------------------------------------

@Composable
internal fun sevColor(sev: Sev): Color {
    val dark = isSystemInDarkTheme()
    return when (sev) {
        Sev.OK -> if (dark) Color(0xFF66BB6A) else Color(0xFF2E7D32)
        Sev.WARN -> if (dark) Color(0xFFFFB74D) else Color(0xFFE65100)
        Sev.BAD -> MaterialTheme.colorScheme.error
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

@StringRes
internal fun sevLabel(sev: Sev): Int = when (sev) {
    Sev.OK -> R.string.sev_ok
    Sev.WARN -> R.string.sev_warn
    Sev.BAD -> R.string.sev_bad
    Sev.INFO -> R.string.sev_info
    Sev.UNKNOWN -> R.string.sev_unknown
}

internal fun sevIcon(sev: Sev): ImageVector = when (sev) {
    Sev.OK -> Icons.Filled.CheckCircle
    Sev.WARN -> Icons.Filled.Warning
    Sev.BAD -> Icons.Filled.Error
    Sev.UNKNOWN -> Icons.Filled.HelpOutline
    else -> Icons.Filled.Info
}

@Composable
private fun CheckRow(c: Check, onFix: (Fix) -> Unit) {
    val fix = c.fix
    ListRow(
        title = stringResource(c.title),
        supporting = stringResource(c.detail, *c.args.toTypedArray()),
        icon = sevIcon(c.sev),
        iconDescription = stringResource(sevLabel(c.sev)),
        iconTint = sevColor(c.sev),
        below = if (fix != null && (c.sev == Sev.WARN || c.sev == Sev.BAD)) {
            { TextAction(stringResource(fixLabel(fix)), { onFix(fix) }) }
        } else {
            null
        },
    )
}

@StringRes
internal fun fixLabel(f: Fix): Int = when (f) {
    Fix.ACCESSIBILITY -> R.string.fix_accessibility
    Fix.ADMIN -> R.string.fix_admin
    Fix.BATTERY -> R.string.fix_battery
    Fix.NOTIFICATIONS -> R.string.fix_notifications
    Fix.STRONG_GUIDE -> R.string.fix_strong_guide
    Fix.MORE_TAB -> R.string.fix_more
}

/** Opens the screen where the person can fix the problem. Nothing is changed without their action there. */
internal fun openFix(ctx: Context, fix: Fix, onNavigate: (Int) -> Unit) {
    // Same launch as the buttons on the Home tab. The device-admin approval screen must be started from
    // an Activity WITHOUT FLAG_ACTIVITY_NEW_TASK (the Home button does exactly that); other Settings
    // screens are opened as before. A failure is reported instead of being swallowed.
    fun go(i: Intent, newTask: Boolean = true, @StringRes failed: Int = R.string.settings_open_failed) {
        val activity = generateSequence(ctx) { (it as? android.content.ContextWrapper)?.baseContext }
            .firstOrNull { it is android.app.Activity }
        Session.trip()
        try {
            if (activity != null && !newTask) {
                activity.startActivity(i)
            } else {
                ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
        } catch (e: Exception) {
            Session.cancelTrip()
            android.widget.Toast.makeText(ctx, ctx.getString(failed), android.widget.Toast.LENGTH_LONG).show()
        }
    }
    when (fix) {
        Fix.ACCESSIBILITY -> go(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        Fix.ADMIN -> go(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, Policy.admin(ctx))
                .putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, ctx.getString(R.string.admin_desc)),
            newTask = false,
            failed = R.string.admin_open_failed,
        )
        Fix.BATTERY -> {
            Session.trip()
            if (!app.magen.lock.BatteryExemption.open(ctx)) {
                Session.cancelTrip()
                android.widget.Toast.makeText(ctx, ctx.getString(R.string.settings_open_failed), android.widget.Toast.LENGTH_LONG).show()
            }
        }
        Fix.NOTIFICATIONS ->
            if (Build.VERSION.SDK_INT >= 26) {
                go(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
            } else {
                go(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.parse("package:${ctx.packageName}")))
            }
        Fix.STRONG_GUIDE -> Session.showGuide = true
        Fix.MORE_TAB -> onNavigate(Tabs.SETTINGS)
    }
}

@Composable
fun HomeTab(onNavigate: (Int) -> Unit) {
    val ctx = LocalContext.current
    val p = rememberPerms()
    var tick by remember { mutableIntStateOf(0) }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { tick++ }
    val locked = Store.locked
    val health = remember(
        tick, p, locked, Store.blockPlay, Store.blockApk, Store.blockedSettings,
        Store.customKeywords, Store.protect, Store.blockingEnabled, Store.level,
    ) { computeHealth(ctx) }
    val problems = health.checks.filter { (it.sev == Sev.WARN || it.sev == Sev.BAD) && it.fix != null }
    val ruleCount = (if (Store.blockPlay) 1 else 0) +
        (if (Store.blockApk) 1 else 0) + Store.customKeywords.size

    val on = Store.blockingEnabled
    // 1 = choose how to turn blocking off, 2 = choose how to bring it back.
    var dialog by remember { mutableIntStateOf(0) }
    // An action that waits for the code (turning blocking off, or lengthening a pause).
    var pendingAction by remember { mutableStateOf<(() -> Unit)?>(null) }
    if (pendingAction != null) {
        PinGate(
            title = stringResource(R.string.home_pin_title),
            subtitle = null,
            onCancel = { pendingAction = null },
        ) {
            val act = pendingAction
            pendingAction = null
            act?.invoke()
        }
        return
    }
    val minute = 60_000L
    val durations = listOf(
        15 * minute to R.string.dur_15, 30 * minute to R.string.dur_30,
        60 * minute to R.string.dur_60, 120 * minute to R.string.dur_120,
    )
    if (dialog == 1) {
        HomeChoiceDialog(
            title = stringResource(R.string.home_dlg_off_title),
            onDismiss = { dialog = 0 },
            options = listOf(stringResource(R.string.home_dlg_off_forever) to { dialog = 0; pendingAction = { Store.updateBlockingEnabled(false) }; Unit }) +
                durations.map { (ms, label) ->
                    stringResource(R.string.home_dlg_off_for, stringResource(label)) to { dialog = 0; pendingAction = { Store.pauseFor(ms) }; Unit }
                },
        )
    } else if (dialog == 2) {
        val left = if (Store.pausedUntil > 0L) Store.pausedUntil - System.currentTimeMillis() else Long.MAX_VALUE
        HomeChoiceDialog(
            title = stringResource(R.string.home_dlg_on_title),
            onDismiss = { dialog = 0 },
            options = listOf(stringResource(R.string.home_resume) to { dialog = 0; Store.updateBlockingEnabled(true); Unit }) +
                durations.map { (ms, label) ->
                    stringResource(R.string.home_dlg_on_in, stringResource(label)) to {
                        dialog = 0
                        // Staying off for longer than a pause already running needs the code; anything shorter does not.
                        if (ms > left) pendingAction = { Store.pauseFor(ms) } else Store.pauseFor(ms)
                        Unit
                    }
                },
        )
    }
    val scheme = MaterialTheme.colorScheme
    MagenScreen {
        // The state in plain text, and one button that pauses or resumes every blocking at once.
        // This switch controls user-configured blocking rules; Magen's self-protection stays independent.
        val timedApps = app.magen.lock.RuleStore.config.apps.filterValues { it.schedule != null && !it.isEmpty }.keys
        val appCount = (Store.locked.keys + timedApps).size
        val groupsOn = app.magen.lock.BlockGroups.groups.count { it.enabled }
        val installs = listOf(Store.blockPlay, Store.blockApk).count { it }
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                stringResource(if (on) R.string.home_on else R.string.home_off),
                style = MaterialTheme.typography.headlineMedium, color = scheme.onSurface,
            )
            Text(
                if (!on && Store.pausedUntil > 0L) stringResource(
                    R.string.home_paused_until,
                    android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(Store.pausedUntil)),
                ) else stringResource(if (on) R.string.home_on_hint else R.string.home_off_hint),
                style = MaterialTheme.typography.bodyMedium, color = scheme.onSurfaceVariant,
            )
        }
        Surface(shape = RoundedCornerShape(16.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                listOf(
                    "קבוצות חסימה פעילות" to "$groupsOn מתוך ${app.magen.lock.BlockGroups.groups.size}",
                    "אפליקציות חסומות" to "$appCount",
                    "חלקי הגדרות חסומים" to "${Store.blockedSettings.size}",
                    "מילות מפתח" to "${Store.customKeywords.size}",
                    "חסימות התקנה" to if (installs == 0) "כבויות" else "$installs מתוך 2",
                ).forEachIndexed { i, (k, v) ->
                    if (i > 0) androidx.compose.material3.HorizontalDivider(color = scheme.outlineVariant)
                    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(k, color = scheme.onSurfaceVariant)
                        Text(v, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
                    }
                }
            }
        }
        PrimaryButton(
            if (on) "השהיית כל החסימות" else "הפעלת כל החסימות",
            { dialog = if (Store.blockingEnabled) 1 else 2 },
            Modifier.testTag("home_master"),
        )

        if (problems.isNotEmpty() && hasAnyRule() && Store.blockingEnabled) {
            Surface(
                onClick = { onNavigate(Tabs.NOTIFICATIONS) },
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(28.dp),
                color = scheme.errorContainer,
            ) {
                Row(
                    Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(Icons.Outlined.Warning, contentDescription = null, tint = scheme.error)
                    Text(
                        stringResource(R.string.home_problems, problems.size),
                        modifier = Modifier.weight(1f),
                        color = scheme.onErrorContainer,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }
        }

        ActiveToolsBanner()

        Text(stringResource(R.string.home_quick), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface, modifier = Modifier.padding(top = 8.dp))
        TileGrid {
            tile { m ->
                ActionTile(Icons.Outlined.Shield, stringResource(R.string.home_action_protection), null, m) { onNavigate(Tabs.PROTECTION) }
            }
        }
    }
}

@Composable
private fun HomeStat(modifier: Modifier, icon: androidx.compose.ui.graphics.vector.ImageVector, value: Int, @StringRes label: Int, onClick: () -> Unit) {
    Surface(onClick = onClick, modifier = modifier, shape = RoundedCornerShape(20.dp), color = Color.Transparent) {
        Column(Modifier.padding(vertical = 8.dp, horizontal = 4.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text("$value", style = MaterialTheme.typography.headlineMedium)
            Text(stringResource(label), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun HomeAction(icon: androidx.compose.ui.graphics.vector.ImageVector, @StringRes label: Int, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth(),
        color = androidx.compose.ui.graphics.Color.Transparent,
    ) {
        Row(
            Modifier.padding(vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        }
    }
}

// ---- Protection tab: per-option state (Stage 5) ----------------------------------------------

/** One line under an option: what its saved setting is, and whether a running mechanism enforces it. */
class Line(
    val sev: Sev,
    @StringRes val text: Int,
    val fix: Fix? = null,
    val args: List<Any> = emptyList(),
    @StringRes val title: Int? = null,
)

private fun androidRestricts(ctx: Context, key: String): Boolean =
    runCatching { ctx.getSystemService(android.os.UserManager::class.java).hasUserRestriction(key) }.getOrDefault(false)

fun playLine(running: Boolean): Line = when {
    !Store.blockPlay -> Line(Sev.INFO, R.string.ln_off)
    running -> Line(Sev.OK, R.string.ln_play_ok)
    else -> Line(Sev.BAD, R.string.ln_needs_service, Fix.ACCESSIBILITY)
}

fun apkLine(ctx: Context, p: Perms, running: Boolean): Line {
    if (!Store.blockApk) return Line(Sev.INFO, R.string.ln_off)
    // With Device Owner, Android keeps its own restriction; read it from Android, not from the saved setting.
    val androidOn = p.owner && androidRestricts(ctx, android.os.UserManager.DISALLOW_INSTALL_UNKNOWN_SOURCES)
    return when {
        running && androidOn -> Line(Sev.OK, R.string.ln_apk_both)
        running -> Line(Sev.OK, R.string.ln_apk_service)
        androidOn -> Line(Sev.WARN, R.string.ln_apk_android_only, Fix.ACCESSIBILITY)
        else -> Line(Sev.BAD, R.string.ln_needs_service, Fix.ACCESSIBILITY)
    }
}

fun settingsLine(running: Boolean): Line {
    val groups = Store.blockedSettings.size
    val words = Store.customKeywords.size
    return when {
        groups + words == 0 -> Line(Sev.INFO, R.string.ln_settings_none)
        running -> Line(Sev.OK, R.string.ln_settings_ok, null, listOf(groups, words))
        else -> Line(Sev.BAD, R.string.ln_needs_service, Fix.ACCESSIBILITY)
    }
}

fun selfLine(p: Perms, running: Boolean): Line = when {
    !Store.protect -> Line(Sev.INFO, R.string.ln_off)
    Store.uninstallAllowed() -> Line(Sev.WARN, R.string.ln_self_paused)
    running && p.admin -> Line(Sev.OK, R.string.ln_self_ok)
    running -> Line(Sev.WARN, R.string.ln_self_no_admin, Fix.ADMIN)
    p.admin -> Line(Sev.WARN, R.string.ln_self_no_service, Fix.ACCESSIBILITY)
    else -> Line(Sev.BAD, R.string.ln_self_none, Fix.ACCESSIBILITY)
}

// Device Owner and the regular device admin are different things; each line names itself and says so.
fun ownerLine(p: Perms): Line = when {
    p.owner -> Line(Sev.OK, R.string.own_on, title = R.string.own_title)
    Store.level == "strong" -> Line(Sev.WARN, R.string.own_missing, Fix.STRONG_GUIDE, title = R.string.own_title)
    else -> Line(Sev.INFO, R.string.own_na, title = R.string.own_title)
}

fun adminLine(p: Perms): Line =
    if (p.admin) {
        Line(Sev.OK, R.string.adm_on, title = R.string.adm_title)
    } else {
        Line(Sev.WARN, R.string.adm_off, Fix.ADMIN, title = R.string.adm_title)
    }

@Composable
fun StatusLine(line: Line, onFix: (Fix) -> Unit) {
    val attention = line.sev == Sev.BAD || line.sev == Sev.WARN
    // A switch already shows on/off by colour: say nothing unless something needs attention.
    if (!attention && line.title == null) return
    Column(Modifier.fillMaxWidth().padding(start = 44.dp, bottom = 8.dp)) {
        if (line.title != null) Text(stringResource(line.title), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (attention) Icon(sevIcon(line.sev), stringResource(sevLabel(line.sev)), tint = sevColor(line.sev), modifier = Modifier.padding(top = 2.dp).size(16.dp))
            Text(
                stringResource(line.text, *line.args.toTypedArray()),
                style = MaterialTheme.typography.bodySmall,
                color = if (attention) sevColor(line.sev) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        val fix = line.fix
        if (fix != null && attention) {
            TextButton(onClick = { onFix(fix) }, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 0.dp)) { Text(stringResource(fixLabel(fix))) }
        }
    }
}

/** A small dialog with one tappable line per choice. */
@Composable
private fun HomeChoiceDialog(title: String, onDismiss: () -> Unit, options: List<Pair<String, () -> Unit>>) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (label, act) ->
                    Text(
                        label,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).clickable(onClick = act).padding(horizontal = 8.dp, vertical = 14.dp),
                    )
                }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}
