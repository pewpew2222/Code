package com.chaptervoice.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.chaptervoice.app.AppSettings
import com.chaptervoice.app.R
import java.util.Locale
import kotlin.math.roundToInt

/** How the text looks in the reading mode. */
data class ReadingLook(
    val fontSize: Int = 19,
    /** Line height as a multiple of the font size. */
    val lineSpacing: Float = 1.6f,
    val colors: String = "app",
    val width: String = "full",
    val font: String = "literata",
    val justify: Boolean = false,
) {
    fun encode() = listOf(fontSize, lineSpacing, colors, width, font, justify).joinToString(";")

    val fontFamily: FontFamily
        get() = when (font) {
            "serif" -> FontFamily.Serif
            "sans" -> FontFamily.SansSerif
            "mono" -> FontFamily.Monospace
            else -> ReadingFont
        }

    /** Extra space on each side: a shorter line is easier to follow. */
    val sideMargin: Dp
        get() = when (width) {
            "wide" -> 14.dp
            "medium" -> 32.dp
            "narrow" -> 54.dp
            else -> 0.dp
        }

    companion object {
        fun decode(text: String?): ReadingLook {
            val p = text?.split(';') ?: return ReadingLook()
            return runCatching {
                ReadingLook(p[0].toInt(), p[1].toFloat(), p[2], p[3], p[4], p[5].toBoolean())
            }.getOrDefault(ReadingLook())
        }

        /** Background and text colour of each choice ("app" follows the app's theme). */
        val PALETTES: List<Triple<String, Color, Color>> = listOf(
            Triple("black", Color(0xFF000000), Color(0xFFC9C9C9)),
            Triple("dark", Color(0xFF1C1C1E), Color(0xFFDADADA)),
            Triple("night", Color(0xFF14110D), Color(0xFFD9B98A)),
            Triple("sepia", Color(0xFFF3E9D2), Color(0xFF4E3B2A)),
            Triple("paper", Color(0xFFF7F5EF), Color(0xFF2B2B2B)),
            Triple("white", Color(0xFFFFFFFF), Color(0xFF111111)),
        )
    }
}

internal var AppSettings.readingLook: ReadingLook
    get() = ReadingLook.decode(readingLookText)
    set(value) { readingLookText = value.encode() }

/** The look's background and text colours. */
@Composable
internal fun ReadingLook.palette(): Pair<Color, Color> =
    ReadingLook.PALETTES.firstOrNull { it.first == colors }?.let { it.second to it.third }
        ?: (MaterialTheme.colorScheme.surface to MaterialTheme.colorScheme.onSurface)

/** The reading mode's appearance: text size, line spacing, colours, line length, font. */
@Composable
internal fun ReadingLookSheet(look: ReadingLook, onChange: (ReadingLook) -> Unit, onDismiss: () -> Unit) {
    Sheet(stringResource(R.string.look_title), onDismiss) {
        Surface(color = MaterialTheme.colorScheme.surfaceContainer, shape = RoundedCornerShape(18.dp)) {
            Column {
                SliderRow(
                    stringResource(R.string.look_size), "${look.fontSize}",
                    look.fontSize.toFloat(), 12f..34f,
                    onChange = { onChange(look.copy(fontSize = it.roundToInt())) }, onDone = {},
                )
                SliderRow(
                    stringResource(R.string.look_spacing), String.format(Locale.ROOT, "%.1f", look.lineSpacing),
                    look.lineSpacing, 1.1f..2.4f,
                    onChange = { onChange(look.copy(lineSpacing = (it * 10).roundToInt() / 10f)) }, onDone = {},
                )
            }
        }
        LookLabel(stringResource(R.string.look_colors))
        Row(
            Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            val app = MaterialTheme.colorScheme.surface to MaterialTheme.colorScheme.onSurface
            (listOf(Triple("app", app.first, app.second)) + ReadingLook.PALETTES).forEach { (id, bg, fg) ->
                val selected = look.colors == id
                Box(
                    Modifier
                        .size(52.dp)
                        .clip(CircleShape)
                        .background(bg)
                        .border(if (selected) 3.dp else 1.dp, if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, CircleShape)
                        .pressable(onClick = { onChange(look.copy(colors = id)) }),
                    contentAlignment = Alignment.Center,
                ) { Text("Aa", color = fg, fontWeight = FontWeight.SemiBold) }
            }
        }
        LookLabel(stringResource(R.string.look_width))
        Choices(
            listOf("full" to R.string.look_width_full, "wide" to R.string.look_width_wide, "medium" to R.string.look_width_medium, "narrow" to R.string.look_width_narrow),
            look.width,
        ) { onChange(look.copy(width = it)) }
        LookLabel(stringResource(R.string.look_font))
        Choices(
            listOf("literata" to R.string.look_font_literata, "serif" to R.string.look_font_serif, "sans" to R.string.look_font_sans, "mono" to R.string.look_font_mono),
            look.font,
        ) { onChange(look.copy(font = it)) }
        LookLabel(stringResource(R.string.look_align))
        Choices(
            listOf("left" to R.string.look_align_left, "justify" to R.string.look_align_justify),
            if (look.justify) "justify" else "left",
        ) { onChange(look.copy(justify = it == "justify")) }
        FilterChip(
            selected = false,
            onClick = { onChange(ReadingLook()) },
            label = { Text(stringResource(R.string.look_reset)) },
            modifier = Modifier.padding(top = 8.dp),
        )
    }
}

@Composable
private fun LookLabel(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 14.dp, bottom = 2.dp, start = 4.dp),
    )
}

@Composable
private fun Choices(options: List<Pair<String, Int>>, selected: String, onPick: (String) -> Unit) {
    Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { (id, label) ->
            FilterChip(selected = selected == id, onClick = { onPick(id) }, label = { Text(stringResource(label)) })
        }
    }
}
