package com.chiraglabs.meru.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.ui.theme.Elevation
import com.chiraglabs.meru.ui.theme.Roles
import com.chiraglabs.meru.ui.theme.MeruMono
import com.chiraglabs.meru.ui.theme.elevation

private val PanelShape = RoundedCornerShape(22.dp)

/** Caps section label above a panel: "YOUR DAY". */
@Composable
fun SectionLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text.uppercase(),
        style = MaterialTheme.typography.labelSmall.copy(fontSize = 12.sp),
        color = MaterialTheme.colorScheme.onSurface,
        modifier = modifier
            .padding(start = 22.dp, end = 22.dp, top = 24.dp, bottom = 8.dp)
            .semantics { heading() },
    )
}

/** A white panel at e1 that holds [AppRow]s; rows draw their own hairlines. */
@Composable
fun AppPanel(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier = modifier
            .padding(horizontal = 16.dp)
            .fillMaxWidth()
            .elevation(Elevation.E1, PanelShape)
            .clip(PanelShape)
            .background(MaterialTheme.colorScheme.surface),
        content = content,
    )
}

/**
 * Row (Build plan §3): 56 dp, label left, value and sub-value right, chevron
 * when it opens something. A hairline divides rows inside a panel only, so the
 * first row in a panel passes [divider] = false.
 */
@Composable
fun AppRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    value: String? = null,
    valueMono: Boolean = false,
    valueColor: Color = MaterialTheme.colorScheme.onSurfaceVariant,
    divider: Boolean = true,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier.fillMaxWidth()) {
        if (divider) Hairline()
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier)
                .heightIn(min = 56.dp)
                .padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurface)
                if (subtitle != null) {
                    Text(
                        subtitle,
                        style = MaterialTheme.typography.bodySmall.copy(fontSize = 12.sp, lineHeight = 16.sp),
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 1.dp),
                    )
                }
            }
            if (value != null) {
                Spacer(Modifier.width(12.dp))
                // A time: only its digits in the mono face, so "9 pm" keeps a normal space (audit 08).
                Text(
                    if (valueMono) digitsMono(value) else androidx.compose.ui.text.AnnotatedString(value),
                    style = MaterialTheme.typography.labelLarge.copy(fontSize = 13.sp),
                    color = valueColor,
                )
            }
            if (trailing != null) {
                Spacer(Modifier.width(12.dp))
                trailing()
            }
            if (chevron) {
                Spacer(Modifier.width(8.dp))
                Icon(
                    Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                    contentDescription = null,
                    tint = Roles.ink3,
                    modifier = Modifier.size(18.dp),
                )
            }
        }
    }
}

private val CLOCK_DIGITS = Regex("""[0-9][0-9:.–\-]*""")

/**
 * "9 pm", "6:15 am", "10:30 pm–6:15 am": the digits in the mono face, the words
 * and spaces in the text face. A whole time in mono puts a full character's
 * width between "9" and "pm" (audit finding 08).
 */
fun digitsMono(text: String): androidx.compose.ui.text.AnnotatedString = androidx.compose.ui.text.buildAnnotatedString {
    var at = 0
    val mono = androidx.compose.ui.text.SpanStyle(fontFamily = MeruMono.kicker.fontFamily, fontWeight = FontWeight.Bold)
    for (m in CLOCK_DIGITS.findAll(text)) {
        append(text.substring(at, m.range.first))
        pushStyle(mono)
        append(m.value)
        pop()
        at = m.range.last + 1
    }
    append(text.substring(at))
}
