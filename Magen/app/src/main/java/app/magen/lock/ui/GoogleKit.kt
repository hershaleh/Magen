package app.magen.lock.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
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
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                pair.forEach { it(Modifier.weight(1f)) }
                if (pair.size == 1) Box(Modifier.weight(1f))
            }
        }
    }
}

interface TileGridScope {
    fun tile(block: @Composable (Modifier) -> Unit)
}

/** A "Security checkup" header: one status shape, and a row with a fix button for each thing that needs attention. */
@Composable
fun CheckupHeader(onFix: (Fix) -> Unit) {
    val ctx = LocalContext.current
    var tick by androidx.compose.runtime.remember { androidx.compose.runtime.mutableIntStateOf(0) }
    androidx.lifecycle.compose.LifecycleEventEffect(androidx.lifecycle.Lifecycle.Event.ON_RESUME) { tick++ }
    val health = androidx.compose.runtime.remember(
        tick, app.magen.lock.Store.blockPlay, app.magen.lock.Store.blockApk, app.magen.lock.Store.protect, app.magen.lock.Store.blockingEnabled,
    ) { computeHealth(ctx) }
    val issues = health.checks.filter { it.sev == Sev.WARN || it.sev == Sev.BAD }
    val scheme = MaterialTheme.colorScheme
    val good = issues.isEmpty()
    Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
        CookieShape(color = if (good) scheme.tertiaryContainer else scheme.errorContainer, size = 112.dp, spinning = false) {
            Icon(
                if (good) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                contentDescription = null,
                tint = if (good) scheme.tertiary else scheme.error,
                modifier = Modifier.size(48.dp),
            )
        }
        Text(
            if (good) androidx.compose.ui.res.stringResource(app.magen.lock.R.string.checkup_ok)
            else androidx.compose.ui.res.stringResource(app.magen.lock.R.string.checkup_issues, issues.size),
            style = MaterialTheme.typography.titleLarge,
            color = scheme.onSurface,
        )
    }
    issues.forEach { c ->
        Surface(shape = RoundedCornerShape(24.dp), color = scheme.surfaceContainer, modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(androidx.compose.ui.res.stringResource(c.title), style = MaterialTheme.typography.titleMedium, color = scheme.onSurface)
                Text(
                    androidx.compose.ui.res.stringResource(c.detail, *c.args.toTypedArray()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = scheme.onSurfaceVariant,
                )
                c.fix?.let { f ->
                    androidx.compose.material3.TextButton(onClick = { onFix(f) }) { Text(androidx.compose.ui.res.stringResource(fixLabel(f))) }
                }
            }
        }
    }
}
