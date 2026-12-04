package app.magen.lock.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.height
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Warning
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * The "cookie": a soft scalloped circle, the shape Google uses for status and avatars.
 * It turns very slowly while protection is on, and stands still when animations are off.
 */
@Composable
fun CookieShape(
    color: Color,
    size: Dp,
    modifier: Modifier = Modifier,
    lobes: Int = 12,
    spinning: Boolean = false,
    content: @Composable () -> Unit = {},
) {
    val animate = spinning && SpecUiPreferences.shouldAnimate(LocalContext.current)
    val angle = if (animate) {
        val t = rememberInfiniteTransition(label = "cookie")
        val a by t.animateFloat(0f, 360f, infiniteRepeatable(tween(60_000, easing = LinearEasing), RepeatMode.Restart), label = "cookie-angle")
        a
    } else 0f
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size).rotate(angle)) {
            val r = this.size.minDimension / 2f
            val amp = 0.055f
            val path = Path()
            val steps = 240
            for (i in 0..steps) {
                val th = (2.0 * PI * i / steps)
                val rad = r * (1f - amp) * (1f + amp * cos(lobes * th).toFloat())
                val x = this.size.width / 2f + (rad * cos(th)).toFloat()
                val y = this.size.height / 2f + (rad * sin(th)).toFloat()
                if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
            }
            path.close()
            drawPath(path, color)
        }
        content()
    }
}

/** A rounded tile for a single action or area: icon, title and one quiet line. */
@Composable
fun ActionTile(
    icon: ImageVector,
    title: String,
    subtitle: String?,
    modifier: Modifier = Modifier,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier.heightIn(min = 112.dp),
        shape = RoundedCornerShape(28.dp),
        color = if (active) scheme.primaryContainer else scheme.surfaceContainer,
    ) {
        Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Icon(icon, contentDescription = null, tint = if (active) scheme.onPrimaryContainer else scheme.primary, modifier = Modifier.size(26.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, style = MaterialTheme.typography.titleMedium, color = if (active) scheme.onPrimaryContainer else scheme.onSurface)
                if (subtitle != null) Text(
                    subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = if (active) scheme.onPrimaryContainer.copy(alpha = 0.8f) else scheme.onSurfaceVariant,
                )
            }
        }
    }
}

/** Lays tiles out two to a row, so a list of them reads as a grid. */
@Composable
fun TileGrid(content: @Composable TileGridScope.() -> Unit) {
    val items = mutableListOf<@Composable (Modifier) -> Unit>()
    object : TileGridScope {
        override fun tile(block: @Composable (Modifier) -> Unit) { items += block }
    }.content()
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        items.chunked(2).forEach { pair ->
            // Both tiles in a row take the height of the taller one, so the grid stays even.
            Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

interface TileGridScope {
    fun tile(block: @Composable (Modifier) -> Unit)
}

/** The things that need fixing right now: warnings and problems from the health check. */
@Composable
private fun rememberIssues(): List<Check> {
    val ctx = LocalContext.current
    var tick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { tick++ }
    val health = androidx.compose.runtime.remember(
        tick, app.magen.lock.Store.blockPlay, app.magen.lock.Store.blockApk, app.magen.lock.Store.protect, app.magen.lock.Store.blockingEnabled,
    ) { computeHealth(ctx) }
    return health.checks.filter { it.sev == Sev.WARN || it.sev == Sev.BAD }
}

/** A single quiet line that says something needs attention and opens Notifications, where the details are. Hidden when all is well. */
@Composable
fun IssuesBanner(onOpen: () -> Unit) {
    val issues = rememberIssues()
    if (issues.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Surface(onClick = onOpen, shape = RoundedCornerShape(20.dp), color = scheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Filled.Warning, contentDescription = null, tint = scheme.error, modifier = Modifier.size(20.dp))
            Text(androidx.compose.ui.res.stringResource(app.magen.lock.R.string.checkup_issues, issues.size), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = scheme.onErrorContainer)
            Text(androidx.compose.ui.res.stringResource(app.magen.lock.R.string.checkup_details), style = MaterialTheme.typography.labelLarge, color = scheme.onErrorContainer)
        }
    }
}

/** The full list for the Notifications screen: what needs fixing, why, and a button that fixes it. */
@Composable
fun IssuesList(onFix: (Fix) -> Unit) {
    val issues = rememberIssues()
    if (issues.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(androidx.compose.ui.res.stringResource(app.magen.lock.R.string.checkup_issues, issues.size), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
        issues.forEach { c ->
            Surface(shape = RoundedCornerShape(20.dp), color = scheme.errorContainer.copy(alpha = 0.55f), modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(androidx.compose.ui.res.stringResource(c.title), style = MaterialTheme.typography.titleSmall, color = scheme.onSurface)
                    Text(androidx.compose.ui.res.stringResource(c.detail, *c.args.toTypedArray()), style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant)
                    c.fix?.let { f -> androidx.compose.material3.TextButton(onClick = { onFix(f) }) { Text(androidx.compose.ui.res.stringResource(fixLabel(f))) } }
                }
            }
        }
    }
}

/** A small colour picker: a saturation/brightness square, a hue bar and a hex field. */
@Composable
fun ColorPickerDialog(initial: Color, onDismiss: () -> Unit, onPick: (Color) -> Unit) {
    val hsv = androidx.compose.runtime.remember {
        val a = FloatArray(3)
        android.graphics.Color.colorToHSV(initial.toArgb(), a)
        androidx.compose.runtime.mutableStateOf(a)
    }
    var hue by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(hsv.value[0]) }
    var sat by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(hsv.value[1]) }
    var value by androidx.compose.runtime.remember { androidx.compose.runtime.mutableFloatStateOf(hsv.value[2]) }
    val color = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, sat, value)))
    var hex by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf("") }
    val shownHex = if (hex.isNotEmpty()) hex else "%06X".format(color.toArgb() and 0xFFFFFF)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(androidx.compose.ui.res.stringResource(app.magen.lock.R.string.accent_custom)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                val hueColor = Color(android.graphics.Color.HSVToColor(floatArrayOf(hue, 1f, 1f)))
                Canvas(
                    Modifier.fillMaxWidth().height(160.dp).clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            fun set(o: androidx.compose.ui.geometry.Offset) {
                                sat = (o.x / size.width).coerceIn(0f, 1f)
                                value = 1f - (o.y / size.height).coerceIn(0f, 1f)
                                hex = ""
                            }
                            awaitEachGesture {
                                val d = awaitFirstDown()
                                set(d.position)
                                do {
                                    val e = awaitPointerEvent()
                                    e.changes.forEach { if (it.pressed) { set(it.position); it.consume() } }
                                } while (e.changes.any { it.pressed })
                            }
                        },
                ) {
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color.White, hueColor)))
                    drawRect(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color.Black)))
                    val c = androidx.compose.ui.geometry.Offset(sat * size.width, (1f - value) * size.height)
                    drawCircle(Color.White, radius = 11.dp.toPx(), center = c, style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                }
                Canvas(
                    Modifier.fillMaxWidth().height(24.dp).clip(RoundedCornerShape(12.dp))
                        .pointerInput(Unit) {
                            awaitEachGesture {
                                val d = awaitFirstDown()
                                hue = (d.position.x / size.width).coerceIn(0f, 1f) * 360f; hex = ""
                                do {
                                    val e = awaitPointerEvent()
                                    e.changes.forEach { if (it.pressed) { hue = (it.position.x / size.width).coerceIn(0f, 1f) * 360f; hex = ""; it.consume() } }
                                } while (e.changes.any { it.pressed })
                            }
                        },
                ) {
                    drawRect(androidx.compose.ui.graphics.Brush.horizontalGradient((0..6).map { Color(android.graphics.Color.HSVToColor(floatArrayOf(it * 60f, 1f, 1f))) }))
                    drawCircle(Color.White, radius = 11.dp.toPx(), center = androidx.compose.ui.geometry.Offset(hue / 360f * size.width, size.height / 2f), style = androidx.compose.ui.graphics.drawscope.Stroke(3.dp.toPx()))
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(40.dp).clip(androidx.compose.foundation.shape.CircleShape).background(color))
                    androidx.compose.material3.OutlinedTextField(
                        value = shownHex,
                        onValueChange = { t ->
                            val clean = t.removePrefix("#").filter { it.isLetterOrDigit() }.take(6).uppercase()
                            hex = clean
                            if (clean.length == 6) runCatching {
                                val a = FloatArray(3)
                                android.graphics.Color.colorToHSV(0xFF000000.toInt() or clean.toInt(16), a)
                                hue = a[0]; sat = a[1]; value = a[2]
                            }
                        },
                        prefix = { Text("#") },
                        singleLine = true,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onPick(color) }) { Text(androidx.compose.ui.res.stringResource(app.magen.lock.R.string.confirm)) } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(androidx.compose.ui.res.stringResource(app.magen.lock.R.string.cancel)) } },
    )
}
