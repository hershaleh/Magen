package app.magen.lock.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.draw.alpha
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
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
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth().padding(bottom = 20.dp)) {
        if (title != null) Text(title, style = androidx.compose.material3.MaterialTheme.typography.labelLarge, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 2.dp))
        if (subtitle != null) Text(subtitle, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant, modifier = Modifier.padding(bottom = 4.dp))
        content()
    }
}

/** The big title at the top of a page. */
@Composable
fun PageTitle(text: String, modifier: Modifier = Modifier) {
    Text(text, style = androidx.compose.material3.MaterialTheme.typography.headlineSmall, modifier = modifier.fillMaxWidth().padding(top = 8.dp, bottom = 12.dp))
}

/** Same chip everywhere: a quiet tonal pill that fills with the accent tone when selected. */
@Composable
fun FilterChip(
    selected: Boolean,
    onClick: () -> Unit,
    label: @Composable () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: androidx.compose.ui.graphics.Shape? = null,
    leadingIcon: (@Composable () -> Unit)? = null,
) {
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    val tick: @Composable () -> Unit = {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
    }
    androidx.compose.material3.FilterChip(
        selected = selected,
        onClick = onClick,
        label = label,
        modifier = modifier,
        enabled = enabled,
        leadingIcon = leadingIcon ?: (if (selected) tick else null),
        // Google's own filter chips: a small rounded rectangle with a hairline, filled and ticked when chosen.
        shape = RoundedCornerShape(8.dp),
        colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(
            containerColor = androidx.compose.ui.graphics.Color.Transparent,
            selectedContainerColor = cs.secondaryContainer,
            selectedLabelColor = cs.onSecondaryContainer,
            selectedLeadingIconColor = cs.onSecondaryContainer,
        ),
        border = androidx.compose.material3.FilterChipDefaults.filterChipBorder(
            enabled = enabled,
            selected = selected,
            borderColor = cs.outlineVariant,
            selectedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
        ),
    )
}

/**
 * A single choice from a short list, shown as an outlined field that opens a menu (as in Google's apps),
 * instead of a row of pills.
 */
@Composable
fun ChoiceDropdown(
    options: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var open by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }
    val cs = androidx.compose.material3.MaterialTheme.colorScheme
    androidx.compose.foundation.layout.Box(modifier) {
        androidx.compose.material3.OutlinedButton(
            onClick = { open = true },
            enabled = enabled,
            shape = RoundedCornerShape(8.dp),
            border = BorderStroke(1.dp, cs.outline),
            colors = ButtonDefaults.outlinedButtonColors(contentColor = cs.onSurface),
            modifier = Modifier.fillMaxWidth(),
        ) {
            Text(options.getOrElse(selected) { "" }, Modifier.weight(1f))
            androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.ArrowDropDown, contentDescription = null)
        }
        androidx.compose.material3.DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEachIndexed { i, label ->
                val check: @Composable () -> Unit = {
                    androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                }
                androidx.compose.material3.DropdownMenuItem(
                    text = { Text(label) },
                    onClick = { open = false; onSelect(i) },
                    trailingIcon = if (i == selected) check else null,
                )
            }
        }
    }
}

/** Switch with a check mark in the thumb when on, as in Google's own apps. */
@Composable
fun Switch(
    checked: Boolean,
    onCheckedChange: ((Boolean) -> Unit)?,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    androidx.compose.material3.Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        modifier = modifier,
        enabled = enabled,
        thumbContent = if (checked) {
            { androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(androidx.compose.material3.SwitchDefaults.IconSize)) }
        } else null,
    )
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
        modifier.fillMaxWidth().clickable(enabled = enabled, onClick = onClick).padding(vertical = 14.dp).let { if (enabled) it else it.alpha(0.5f) },
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(20.dp),
    ) {
        androidx.compose.material3.Icon(icon, null, Modifier.size(24.dp), tint = if (danger) cs.error else cs.onSurfaceVariant)
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, style = androidx.compose.material3.MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium, color = if (danger) cs.error else cs.onSurface)
            if (summary != null) Text(summary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = cs.onSurfaceVariant)
            if (status != null) Text(status, style = androidx.compose.material3.MaterialTheme.typography.labelMedium, color = cs.primary, fontWeight = FontWeight.SemiBold)
        }
    }
}

/** A setting with its name and note on one side and a narrow drop-down on the same line. */
@Composable
fun ChoiceRow(title: String, summary: String?, options: List<String>, selected: Int, onSelect: (Int) -> Unit) {
    androidx.compose.foundation.layout.Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp),
        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
    ) {
        androidx.compose.foundation.layout.Column(Modifier.weight(1f)) {
            Text(title, fontWeight = androidx.compose.ui.text.font.FontWeight.Medium)
            if (summary != null) Text(summary, style = androidx.compose.material3.MaterialTheme.typography.bodySmall, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
        }
        ChoiceDropdown(options, selected, onSelect, Modifier.width(150.dp))
    }
}
