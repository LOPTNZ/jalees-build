package jalees.ui

import androidx.compose.foundation.text.BasicText
import androidx.compose.foundation.text.TextAutoSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import jalees.base.Lang
import jalees.base.tr
import jalees.data.Settings

// Jalees's one look (Theme.swift, JLook.swift, DesignSystem.swift): its colours, its three fonts, its sizes and corners.

fun hex(s: String): Color { val h = s.removePrefix("#"); return Color(0xFF000000 or h.toLong(16)) }

@Immutable
data class Look(
    val dark: Boolean, val bg: Color, val surface: Color, val surface2: Color, val line: Color, val ink: Color, val ink2: Color, val primary: Color, val onPrimary: Color, val barLo: Color,
    val accent: Color, val accentInk: Color, val accentSoft: Color, val danger: Color, val star: Color, val stage: Color, val stageInk: Color, val scale: Float) {
    companion object {
        private val light = mapOf("teal" to listOf("#1c5a50", "#8fb8af", "#f4faf8"), "indigo" to listOf("#33449a", "#a6afdc", "#f5f6fd"), "plum" to listOf("#7a2e5c", "#d3a0bd", "#fdf4f8"), "amber" to listOf("#8f520c", "#e3be86", "#fff8ee"))
        private val dark = mapOf("teal" to listOf("#5cc2ae", "#2f6b5f", "#08201b"), "indigo" to listOf("#93a1f2", "#3c4785", "#0c0f2c"), "plum" to listOf("#e48dbf", "#6f3557", "#2a0b1c"), "amber" to listOf("#f2b259", "#7a5426", "#2a1a05"))
        val accents = listOf("teal" to "زمردي", "indigo" to "نيلي", "plum" to "برقوقي", "amber" to "كهرماني")

        fun of(s: Settings, systemDark: Boolean): Look {
            val d = when (s.theme) { "light" -> false; "dark" -> true; else -> systemDark }
            val a = (if (d) dark else light).let { it[s.accent] ?: it.getValue("teal") }.map(::hex)
            val k = when (s.fs) { "s" -> 14f / 15; "l" -> 1.1f; else -> 1f }
            return if (d) Look(true, hex("0e1614"), hex("16211e"), hex("1f2d29"), hex("2c3d38"), hex("e5eeea"), hex("9db2ab"), a[0], a[2], a[1],
                hex("f0ae48"), hex("f3c06f"), hex("3a2c12"), hex("ff8a80"), hex("f2b83a"), hex("070c0b"), hex("eef3f1"), k)
            else Look(false, hex("e9efec"), hex("f8faf9"), hex("dbe5e1"), hex("c6d4cf"), hex("13231f"), hex("4b5f59"), a[0], a[2], a[1],
                hex("d98b1c"), hex("85500a"), hex("f6e3c0"), hex("b3261e"), hex("e0a526"), hex("17211f"), hex("eef3f1"), k)
        }
    }
}

val LocalLook = compositionLocalOf { Look.of(Settings(emptyMap()), true) }
val L: Look @Composable get() = LocalLook.current

/** The space the system's bars take, given by the app (Android's insets; the preview's own). */
@Immutable data class Insets(val top: Dp = 0.dp, val bottom: Dp = 0.dp)
val LocalInsets = compositionLocalOf { Insets() }

/** The three families: words (IBM Plex Sans Arabic), titles (Reem Kufi), passages (Amiri). Set once by the app. */
class Fonts(val body: FontFamily, val display: FontFamily, val quote: FontFamily)
val LocalFonts = staticCompositionLocalOf { Fonts(FontFamily.Default, FontFamily.Default, FontFamily.Serif) }

val Regular = FontWeight.Normal; val Medium = FontWeight.Medium; val Semi = FontWeight.SemiBold; val Bold = FontWeight.Bold

@Composable fun body(size: Number, weight: FontWeight = Regular, color: Color = L.ink) = TextStyle(fontFamily = LocalFonts.current.body, fontSize = (size.toFloat() * L.scale).sp, fontWeight = weight, color = color)
@Composable fun display(size: Number, weight: FontWeight = Semi, color: Color = L.ink) = TextStyle(fontFamily = LocalFonts.current.display, fontSize = (size.toFloat() * L.scale).sp, fontWeight = weight, color = color)
@Composable fun quote(size: Number, weight: FontWeight = Regular, color: Color = L.ink) = TextStyle(fontFamily = LocalFonts.current.quote, fontSize = (size.toFloat() * L.scale).sp, fontWeight = weight, color = color, lineHeight = (size.toFloat() * L.scale * 1.7f).sp)

/** Interface words, in the app's language. Names and what he wrote go through [Plain]. */
@Composable fun T(s: String, style: TextStyle, m: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null, min: TextUnit? = null, line: Float? = null) = Plain(s.tr, style, m, lines, align, min, line)

@Composable fun Plain(s: String, style: TextStyle, m: Modifier = Modifier, lines: Int = Int.MAX_VALUE, align: TextAlign? = null, min: TextUnit? = null, line: Float? = null) {
    // each line reads the way its own first letter does («By إسلام جمال», «Le passe-muraille»), and stands at the app's side
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val st = style.copy(textAlign = align ?: if (rtl) TextAlign.Right else TextAlign.Left, textDirection = if (rtl) TextDirection.ContentOrRtl else TextDirection.ContentOrLtr, lineHeight = line?.let { style.fontSize * it } ?: style.lineHeight)
    BasicText(Lang.rightToLeft(s), m, st, overflow = if (min == null) TextOverflow.Ellipsis else TextOverflow.Clip, maxLines = lines, autoSize = min?.let { TextAutoSize.StepBased(it, style.fontSize, 0.5.sp) })
}
@Composable fun Rich(s: AnnotatedString, style: TextStyle, m: Modifier = Modifier, lines: Int = Int.MAX_VALUE) = BasicText(s, m, style, overflow = TextOverflow.Ellipsis, maxLines = lines)

fun TextStyle.shade(on: Boolean) = if (on) copy(shadow = Shadow(Color.Black.copy(alpha = 0.35f), androidx.compose.ui.geometry.Offset(0f, 2f), 6f)) else this

/** Calm colours, one for each kind of thing. */
enum class Hue(private val light: String, private val dark: String) {
    Teal("1f7a6b", "5cc2ae"), Violet("6a55c2", "ab9cf2"), Amber("a8650f", "f0b25a"), Blue("2f6fb8", "82b6ee"), Coral("c2553a", "f2967d"), Rose("b5466a", "ee93b1"), Green("3a8a52", "7dd197"), Slate("4f6a78", "a2bcc9");
    fun color(d: Boolean) = hex(if (d) dark else light)
}
