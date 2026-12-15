package com.chiraglabs.meru.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoStories
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.EditNote
import androidx.compose.material.icons.outlined.Favorite
import androidx.compose.material.icons.outlined.FitnessCenter
import androidx.compose.material.icons.outlined.Lightbulb
import androidx.compose.material.icons.outlined.LocalFireDepartment
import androidx.compose.material.icons.outlined.LocalFlorist
import androidx.compose.material.icons.outlined.MusicNote
import androidx.compose.material.icons.outlined.Palette
import androidx.compose.material.icons.outlined.Restaurant
import androidx.compose.material.icons.outlined.RunCircle
import androidx.compose.material.icons.outlined.Savings
import androidx.compose.material.icons.outlined.SelfImprovement
import androidx.compose.material.icons.outlined.Sell
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.TrackChanges
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material.icons.outlined.WorkOutline
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.PlatformTextStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.LineHeightStyle
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.chiraglabs.meru.data.TagEntity
import kotlin.math.abs

data class TagAccent(
    val key: String,
    val name: String,
    /** The dot / icon colour on the theme's surfaces. */
    val main: Color,
    /** The same hue for a dot on an inverted (ink) selected chip. */
    val inverseMain: Color,
)

/**
 * Tag colours come from [TagTones]: one OKLCH lightness/chroma for every hue, so
 * every hue carries equal weight on every theme preset (see TagTones docs).
 */
object TagAccentPalette {
    val keys: List<String> = TagTones.keys

    fun get(key: String, darkTheme: Boolean): TagColorDef {
        val t = TagTones.tone(key, darkTheme)
        return TagColorDef(Color(t.main), Color(t.inverse))
    }

    fun resolve(colorKey: String?, id: Long = 0L, name: String = "", darkTheme: Boolean = false): TagAccent {
        val resolvedKey = when {
            colorKey != null && colorKey != "auto" && keys.contains(colorKey) -> colorKey
            else -> {
                val hash = abs(name.hashCode())
                keys[hash % keys.size]
            }
        }
        val def = get(resolvedKey, darkTheme)
        return TagAccent(
            key = resolvedKey,
            name = resolvedKey.replaceFirstChar { it.uppercase() },
            main = def.main,
            inverseMain = def.inverseMain,
        )
    }

    fun resolve(tag: TagEntity, darkTheme: Boolean = false): TagAccent =
        resolve(tag.colorKey, tag.id, tag.name, darkTheme)
}

data class TagColorDef(
    val main: Color,
    val inverseMain: Color,
)

/**
 * Resolves a full [TagAccent] token for a given tag entity.
 */
@Composable
fun tagAccent(tag: TagEntity?): TagAccent {
    if (tag == null) return tagAccent(colorKey = "blue", name = "default")
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return TagAccentPalette.resolve(tag, darkTheme)
}

@Composable
fun tagAccent(colorKey: String?, name: String): TagAccent {
    val darkTheme = MaterialTheme.colorScheme.background.luminance() < 0.5f
    return TagAccentPalette.resolve(colorKey = colorKey, name = name, darkTheme = darkTheme)
}

/**
 * Curated list of 20 high-value tag icons/emojis for personal productivity.
 */
data class TagIconOption(
    val key: String,
    val label: String,
    /** Legacy value some tags stored before icons replaced emoji; still matched on read. */
    val emoji: String,
    /** Monochrome line icon, tinted with the tag colour — the app's icon language. */
    val icon: ImageVector,
)

object TagIconPalette {
    val options = listOf(
        TagIconOption("code", "Code / Tech", "💻", Icons.Outlined.Code),
        TagIconOption("book", "Reading / Study", "📚", Icons.Outlined.AutoStories),
        TagIconOption("mind", "Mindfulness", "🧘", Icons.Outlined.SelfImprovement),
        TagIconOption("fitness", "Workout / Gym", "🏋️", Icons.Outlined.FitnessCenter),
        TagIconOption("run", "Running / Cardio", "🏃", Icons.Outlined.RunCircle),
        TagIconOption("work", "Work / Projects", "💼", Icons.Outlined.WorkOutline),
        TagIconOption("art", "Creative / Art", "🎨", Icons.Outlined.Palette),
        TagIconOption("idea", "Ideas / Notes", "💡", Icons.Outlined.Lightbulb),
        TagIconOption("target", "Goals / Focus", "🎯", Icons.Outlined.TrackChanges),
        TagIconOption("zap", "Energy / Fast", "⚡", Icons.Outlined.Timer),
        TagIconOption("water", "Hydration", "💧", Icons.Outlined.WaterDrop),
        TagIconOption("plant", "Health / Growth", "🌱", Icons.Outlined.LocalFlorist),
        TagIconOption("fire", "Habit Streak", "🔥", Icons.Outlined.LocalFireDepartment),
        TagIconOption("star", "Important", "⭐", Icons.Outlined.Star),
        TagIconOption("heart", "Self-Care", "❤️", Icons.Outlined.Favorite),
        TagIconOption("music", "Music", "🎵", Icons.Outlined.MusicNote),
        TagIconOption("money", "Finance", "💰", Icons.Outlined.Savings),
        TagIconOption("food", "Nutrition", "🥗", Icons.Outlined.Restaurant),
        TagIconOption("edit", "Journal", "✍️", Icons.Outlined.EditNote),
        TagIconOption("tag", "General", "🏷️", Icons.Outlined.Sell),
    )

    private val map: Map<String, TagIconOption> = options.associateBy { it.key }

    fun find(key: String?): TagIconOption? {
        if (key == null) return null
        return map[key] ?: options.firstOrNull { it.emoji == key }
    }
}

@Composable
fun TagIconView(
    icon: String?,
    color: Color,
    modifier: Modifier = Modifier,
    size: Dp = 14.dp,
    fallbackToDot: Boolean = true,
) {
    val option = TagIconPalette.find(icon)
    // A custom emoji typed by the user (not one of ours) is still honoured.
    val emojiText = if (option == null && !icon.isNullOrBlank()) icon else null
    if (option != null) {
        Icon(
            imageVector = option.icon,
            contentDescription = null,
            tint = color,
            modifier = modifier.size(size),
        )
    } else if (emojiText != null) {
        Box(
            modifier = modifier.size(size),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = emojiText,
                fontSize = (size.value * 0.95f).sp,
                lineHeight = size.value.sp,
                style = TextStyle(
                    platformStyle = PlatformTextStyle(includeFontPadding = false),
                    lineHeightStyle = LineHeightStyle(
                        alignment = LineHeightStyle.Alignment.Center,
                        trim = LineHeightStyle.Trim.Both,
                    ),
                ),
                textAlign = TextAlign.Center,
            )
        }
    } else if (fallbackToDot) {
        Box(
            modifier = modifier
                .size(size * 0.55f)
                .clip(CircleShape)
                .background(color),
        )
    }
}
