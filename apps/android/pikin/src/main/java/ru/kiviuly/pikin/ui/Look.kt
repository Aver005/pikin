package ru.kiviuly.pikin.ui

import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import ru.kiviuly.pikin.R

/** Палитра «Янтарь», та же, что у доски на компе. */
object Look {
    val Ground = Color(0xFF0E0C12)
    val Raised = Color(0xFF25222A)
    val Ink = Color(0xFFF0EEF3)
    val Dim = Color(0xFFA29EA9)
    val Amber = Color(0xFFF0A43C)
    val OnAmber = Color(0xFF241402)
    val Light = Color(0xFF8FD3F0)
    val OnLight = Color(0xFF05222E)
}

@OptIn(ExperimentalTextApi::class)
private val Geist = FontFamily(
    listOf(FontWeight.Normal, FontWeight.Medium, FontWeight.SemiBold).map {
        Font(R.font.geist, it, variationSettings = FontVariation.Settings(FontVariation.weight(it.weight)))
    },
)

@Composable
fun PikinTheme(content: @Composable () -> Unit) {
    val colors = darkColorScheme(
        primary = Look.Amber, onPrimary = Look.OnAmber, background = Look.Ground, onBackground = Look.Ink,
        surface = Look.Raised, onSurface = Look.Ink, surfaceContainer = Look.Raised, surfaceContainerHigh = Look.Raised, onSurfaceVariant = Look.Dim,
    )
    MaterialTheme(colors) {
        CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Geist, fontSize = 15.sp, color = Look.Ink), content)
    }
}

object Icons {
    val Send = icon("M4.5 3.500h15a2 2 0 0 1 2 2v9.500a2 2 0 0 1-2 2h-15a2 2 0 0 1-2-2v-9.500a2 2 0 0 1 2-2zM8 21h8M12 17v4M12 13.500v-6M9.200 10l2.800-2.800 2.800 2.800")
    val Feather = icon("M12.700 19a2 2 0 0 0 1.400-.6l6.200-6.200a6 6 0 0 0-8.500-8.500L5.600 9.900A2 2 0 0 0 5 11.300V18a1 1 0 0 0 1 1zM16 8 2 22M17.500 15H9")
    val Check = icon("M5 12.500l4.500 4.500L19 7.500")
    val Feed = icon("M5 3.500h4a1.500 1.500 0 0 1 1.500 1.500v4a1.500 1.500 0 0 1-1.500 1.500h-4a1.500 1.500 0 0 1-1.500-1.500v-4a1.500 1.500 0 0 1 1.500-1.500zM15 3.500h4a1.500 1.500 0 0 1 1.500 1.500v4a1.500 1.500 0 0 1-1.500 1.500h-4a1.500 1.500 0 0 1-1.500-1.500v-4a1.500 1.500 0 0 1 1.500-1.500zM5 13.500h4a1.500 1.500 0 0 1 1.500 1.500v4a1.500 1.500 0 0 1-1.500 1.500h-4a1.500 1.500 0 0 1-1.500-1.500v-4a1.500 1.500 0 0 1 1.500-1.500zM15 13.500h4a1.500 1.500 0 0 1 1.500 1.500v4a1.500 1.500 0 0 1-1.500 1.500h-4a1.500 1.500 0 0 1-1.500-1.500v-4a1.500 1.500 0 0 1 1.500-1.500z")
    val Folder = icon("M3 7.500a2 2 0 0 1 2-2h4l2 2.500h8a2 2 0 0 1 2 2v7.500a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z")
    val Star = icon(STAR)
    val StarFilled = icon(STAR, filled = true)
    val Down = icon("M6 9l6 6 6-6")
    val Zoom = icon("M14.500 4H20v5.500M20 4l-7 7M9.500 20H4v-5.500M4 20l7-7")
    val Document = icon("M6.500 3h7.500l5 5v11.500a1.500 1.500 0 0 1-1.500 1.500h-11a1.500 1.500 0 0 1-1.500-1.500v-15A1.500 1.500 0 0 1 6.500 3zM14 3v5h5M8.500 13h7M8.500 17h4.500")
    val Photo = icon("M5.500 4h13A2.500 2.500 0 0 1 21 6.500v11a2.500 2.500 0 0 1-2.500 2.500h-13A2.500 2.500 0 0 1 3 17.500v-11A2.500 2.500 0 0 1 5.500 4zM4 18l5.500-5 3.500 3 3-2.500 4.500 4M8.700 7.800a1.700 1.700 0 1 0 0 3.400 1.700 1.700 0 0 0 0-3.400z")
    val Recent = icon("M12 3.500a8.500 8.500 0 1 0 0 17 8.500 8.500 0 0 0 0-17zM12 7.500V12l3 2")
    val Pen = icon("M12.500 20H20.500M16.500 4.200a2.150 2.150 0 0 1 3.050 3.050L8.200 18.600l-4 1 1-4z")
    val Paste = icon("M9 4h6v3.200H9zM9 5.500H6.500A1.500 1.500 0 0 0 5 7v12a1.500 1.500 0 0 0 1.500 1.500h11A1.500 1.500 0 0 0 19 19V7a1.500 1.500 0 0 0-1.500-1.500H15M12 10.500v6M9.500 14l2.500 2.500 2.500-2.500")
    val Copy = icon("M9.500 8h9A1.500 1.500 0 0 1 20 9.500v9a1.500 1.500 0 0 1-1.500 1.500h-9A1.500 1.500 0 0 1 8 18.500v-9A1.500 1.500 0 0 1 9.500 8zM16 8V5.500A1.500 1.500 0 0 0 14.500 4h-9A1.500 1.500 0 0 0 4 5.500v9A1.500 1.500 0 0 0 5.500 16H8")
    val Play = icon("M8 5.500v13l10.500-6.500z", filled = true)

    private const val STAR = "M12 3.500l2.600 5.400 5.900.8-4.300 4.100 1.050 5.900L12 16.900l-5.250 2.800 1.050-5.900L3.500 9.700l5.900-.8z"

    // Цвет здесь любой: при показе значок перекрашивается целиком.
    fun icon(path: String, filled: Boolean = false) = ImageVector.Builder(
        defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f,
    ).addPath(
        pathData = addPathNodes(path),
        fill = if (filled) SolidColor(Color.White) else null,
        stroke = SolidColor(Color.White),
        strokeLineWidth = 1.9f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    ).build()
}
