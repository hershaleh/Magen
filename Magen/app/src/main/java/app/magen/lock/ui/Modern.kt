package app.magen.lock.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp

/**
 * Secondary buttons across the app: a soft, rounded, tonal button instead of a thin outlined rectangle.
 * Declared in this package so every existing `OutlinedButton(...)` call picks it up without changes.
 */
@Composable
fun OutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    colors: ButtonColors = ButtonDefaults.filledTonalButtonColors(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    content: @Composable RowScope.() -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = shape,
        colors = colors,
        border = border,
        contentPadding = contentPadding,
        content = content,
    )
}

/** One back control for every sub-page: an arrow (mirrored in right-to-left) with an optional title next to it. */
@Composable
fun BackBar(onBack: () -> Unit, title: String? = null, tag: String? = null, description: String = "חזרה") {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(start = 4.dp, end = 16.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
    ) {
        androidx.compose.material3.IconButton(
            onClick = onBack,
            modifier = if (tag != null) Modifier.testTag(tag) else Modifier,
        ) {
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Filled.ArrowBack, contentDescription = description)
        }
        if (title != null) Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleMedium, fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
    }
}

/**
 * A section with no box around it: a small coloured heading, the content, and a hairline under it.
 * Pages read as one calm list instead of a pile of cards.
 */
@Composable
fun FlatSection(
    title: String?,
    subtitle: String? = null,
    divider: Boolean = true,
    content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit,
) {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
        if (title != null) Text(title, style = androidx.compose.material3.MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Medium, color = cs.primary, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 2.dp))
        if (subtitle != null) Text(subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(start = 16.dp, end = 16.dp, bottom = 6.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.androidx_height(6.dp))
        androidx.compose.material3.Surface(shape = RoundedCornerShape(28.dp), color = cs.group, modifier = Modifier.fillMaxWidth()) {
            androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 8.dp)) { content() }
        }
    }
}

private fun Modifier.androidx_height(h: androidx.compose.ui.unit.Dp): Modifier = this.then(Modifier.height(h))

/** A tappable list row: tinted icon, title with a short summary, an optional status and a chevron. No box. */
@Composable
fun FlatRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    summary: String? = null,
    status: String? = null,
    enabled: Boolean = true,
    danger: Boolean = false,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Row(
        modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 12.dp).let { if (enabled) it else it.alpha(0.5f) },
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(14.dp),
    ) {
        androidx.compose.material3.Surface(shape = RoundedCornerShape(12.dp), color = if (danger) cs.errorContainer else cs.primaryContainer.copy(alpha = 0.7f)) {
            androidx.compose.material3.Icon(icon, null, Modifier.padding(9.dp).size(22.dp), tint = if (danger) cs.onErrorContainer else cs.primary)
        }
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (danger) cs.error else cs.onSurface)
            if (summary != null) Text(summary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            if (status != null) Text(status, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = cs.primary, fontWeight = FontWeight.SemiBold)
        }
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.AutoMirrored.Outlined.KeyboardArrowRight, null, tint = cs.onSurfaceVariant)
    }
}
