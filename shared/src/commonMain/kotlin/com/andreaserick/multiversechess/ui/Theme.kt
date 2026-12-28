package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.ExperimentalTextApi
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Colours of the multiverse view and the app chrome: soft greys with a breath of violet, light or
 * [dark] as the player likes ([Appearance]). The game's own colours mean something: red is the
 * Inferno, violet is Quantum, travel through time and the boards that must be played, teal is
 * Possession, blue is Looking Glass and where the selected piece can go, and green the last move. The app around the
 * boards has no colour of its own, so a game gets more colourful as it gets madder. Nothing is pure
 * black or white, and nothing large has strong contrast, so it's easy on the eyes.
 *
 * In the Inferno the light goes out: black rock, and boards, timelines and controls in its red,
 * whatever the appearance outside. [heat] blends from one to the other, so the colours change as
 * the player passes between them.
 */
internal object Palette {
    /** Whether the multiverse is dark rather than light. */
    var dark by mutableStateOf(false)

    /** 0 in the multiverse, 1 in the Inferno, and in between on the way. */
    var heat by mutableFloatStateOf(0f)

    /** A heat to use instead of [heat] for a moment, without anyone reading it seeing a change. */
    private var fixedHeat: Float? = null

    /** [block]'s result with the colours as they are at [heat]. */
    fun <T> at(heat: Float, block: () -> T): T {
        fixedHeat = heat
        try {
            return block()
        } finally {
            fixedHeat = null
        }
    }

    /** A colour of the multiverse, [light] or [dark], on its way to [hot] in the Inferno. */
    fun mix(light: Long, dark: Long, hot: Long): Color = (fixedHeat ?: heat).let { h ->
        val cool = if (this.dark) dark else light
        when (h) {
            0f -> Color(cool)
            1f -> Color(hot)
            else -> lerp(Color(cool), Color(hot), h)
        }
    }

    // Floor of the multiverse and app background.
    val background get() = mix(0xFFE4E1EA, 0xFF201E26, 0xFF120304)
    val floor get() = mix(0xFFDEDAE6, 0xFF24222B, 0xFF170405)

    /** The dark squares of the menu's wallpaper and of the pattern on the floor, and the band behind every other timeline. */
    val wallpaper get() = mix(0xFFD7D2E0, 0xFF2A2732, 0xFF1F0607)
    val floorCheck get() = mix(0xFFD8D3E1, 0xFF292630, 0xFF1F0607)
    val floorBand get() = mix(0x0A2E2A38, 0x0AFFFFFF, 0x47380A08)
    val card get() = mix(0xFFF3F1F6, 0xFF2E2B36, 0xFF220807)
    val ink get() = mix(0xFF2E2A38, 0xFFDCD8E4, 0xFFF0DDD6)
    val inkSoft get() = mix(0xFF555062, 0xFFA8A2B6, 0xFFE0A493)

    /** Shadows under cards and boards. */
    val slab get() = mix(0xFFC4BED1, 0xFF16151B, 0xFF000000)

    // The present: a lighter column across all timelines.
    val present get() = mix(0x80F3F1F6, 0x12FFFFFF, 0x334A120C)
    val presentEdge get() = mix(0xFFABA4BB, 0xFF5A5468, 0xFF7A2416)

    // Boards: white and grey squares (ash and red in the Inferno); the frame says whose move it is.
    val lightSquare get() = mix(0xFFF0EDF4, 0xFFC8C2D4, 0xFFEBCFC4)
    /** Cracks in squares about to go. */
    val crack get() = mix(0x704A4458, 0x802A2733, 0x803A120A)
    val darkSquare get() = mix(0xFFB4ADC5, 0xFF8780A0, 0xFFC95535)
    /** Squares that Amnesia hides. */
    val forgotten get() = mix(0xFF8D8A99, 0xFF4A4756, 0xFF66261A)
    val whiteBoardFrame get() = mix(0xFFF8F6FA, 0xFFDCD8E4, 0xFFF0DDD6)
    val blackBoardFrame get() = mix(0xFF454052, 0xFF0F0E13, 0xFF0A0202)

    /** Black's pieces, and the outline of White's. */
    val pieceDark get() = mix(0xFF2E2A38, 0xFF1D1B23, 0xFF1C0705)

    // Timelines.
    val ribbon get() = mix(0xFF7A738A, 0xFF756E88, 0xFFC9462A)
    val ribbonInactive get() = mix(0xFFB3ADC0, 0xFF46414F, 0xFF66261A)

    // Accents and highlights, and the text drawn on them.
    val accent get() = mix(0xFF4B455A, 0xFFC9C2DA, 0xFFE8694A)
    val onAccent get() = mix(0xFFF6F4F9, 0xFF211F28, 0xFF1C0502)

    /** The edge of cards, and the outline of secondary controls. */
    val cardEdge get() = mix(0x242E2A38, 0xFF423E4D, 0xFF7A2416)
    val controlEdge get() = mix(0xFF9891A8, 0xFF6E6780, 0xFFB5472F)

    /** The ring around a board that must be played: a band of [must] with checks of [mustCheck]. */
    val must get() = mix(0xFF7253C9, 0xFFA48CEB, 0xFFF0DDD6)
    val mustCheck get() = mix(0xFFCFC3F0, 0xFF4D3F80, 0xFFC95535)
    val lastMove get() = mix(0xCC8EDDBB, 0xCC8EDDBB, 0xCCFFB596)
    val travel get() = mix(0x99A98BFF, 0x99A98BFF, 0xB3E58FD6)
    val selection get() = mix(0xCC4B9DFF, 0xCC4B9DFF, 0xCCFF8A66)
    val target get() = mix(0x804B9DFF, 0x804B9DFF, 0x8CFF8A66)
    val targetDot get() = mix(0xE00A3F91, 0xE00A3F91, 0xE0701A08)
    val travelArrow get() = mix(0xFF7253C9, 0xFFA48CEB, 0xFFF0A3E4)
    val onTravelArrow get() = mix(0xFFFFFFFF, 0xFF1D1B23, 0xFF2B0F20)
    val threat get() = mix(0xFFB83A50, 0xFFE87C8C, 0xFFFF5C86)
    val onThreat get() = mix(0xFFFFFFFF, 0xFF2A0A12, 0xFF2A0614)

    /** A piece just back from the Inferno. */
    val returned get() = mix(0xB3FF8A66, 0xB3FF8A66, 0xB3FFC7B0)

    /** The colour each mode brings: the Inferno's red, Quantum's violet, Possession's teal, Looking Glass's blue, The Crumbling's clay, Treachery's magenta, the Paradox's green and Amnesia's grey. */
    val inferno = Color(0xFFD9583C)
    val quantum = Color(0xFF7A5CD0)
    val possession = Color(0xFF3F8F8A)
    val lookingGlass = Color(0xFF4F86C0)
    val crumbling = Color(0xFFA8674F)
    val treachery = Color(0xFFB3487E)
    val paradox = Color(0xFF5C8F5A)
    val amnesia = Color(0xFF8D8A99)

    /** The notes on the menu's wallpaper: the scientist's, and those of the other hand. */
    val note get() = mix(0xFF5B5570, 0xFFA8A2B6, 0xFFE0A493)
    val otherNote get() = mix(0xFFA8402F, 0xFFE58A76, 0xFFFF8A5C)

    /** The Inferno's red for text and icons on a card. */
    val infernoText get() = mix(0xFFB8402A, 0xFFF08A6E, 0xFFFF8A5C)

    /** Fire, for the way into the Inferno and back: the bright rim and the deep glow behind it. */
    val flame = Color(0xFFFF8A5C)
    val ember = Color(0xFFE0341B)
}

/** The title's typeface at [width] percent: half as wide as usual at 50, half as wide again at 150. */
@OptIn(ExperimentalTextApi::class)
private fun anybody(width: Int, weight: Int) = FontFamily(
    gameFont("anybody", FontWeight.Normal, FontVariation.Settings(FontVariation.weight(weight), FontVariation.width(width.toFloat()))),
)

private val titleLetters = HashMap<Int, FontFamily>()

/** For a letter of the game's title: as heavy as it gets, [width] percent wide. */
internal fun titleLetter(width: Int): FontFamily = titleLetters.getOrPut(width) { anybody(width, weight = 900) }

/** Headings: the title's typeface, a little wide. */
internal val DisplayFamily = anybody(width = 108, weight = 800)

@OptIn(ExperimentalTextApi::class)
private fun archivo(weight: FontWeight) =
    gameFont("archivo", weight, FontVariation.Settings(FontVariation.weight(weight.weight), FontVariation.width(100f)))

/** Everything else: a plain sans, so rules, news and coordinates are easy to read. */
internal val TextFamily = FontFamily(archivo(FontWeight.Normal), archivo(FontWeight.Medium), archivo(FontWeight.SemiBold), archivo(FontWeight.Bold))

/** The two hands in the scientist's notebook. */
internal val ScientistFamily = hand("cedarville")
internal val OtherFamily = hand("reenie")

/** A handwritten typeface, which comes in one weight and width. */
@OptIn(ExperimentalTextApi::class)
private fun hand(name: String) = FontFamily(gameFont(name, FontWeight.Normal, FontVariation.Settings()))

private fun Typography.madness(): Typography {
    // The heading font is heavy as it is: asking for bold too would thicken it artificially.
    fun TextStyle.display() = copy(fontFamily = DisplayFamily, fontWeight = FontWeight.Normal)
    fun TextStyle.text() = copy(fontFamily = TextFamily)
    return copy(
        displayLarge = displayLarge.display(), displayMedium = displayMedium.display(), displaySmall = displaySmall.display(),
        headlineLarge = headlineLarge.display(), headlineMedium = headlineMedium.display(),
        headlineSmall = headlineSmall.display().copy(fontSize = 22.sp),
        titleLarge = titleLarge.display().copy(fontSize = 19.sp),
        titleMedium = titleMedium.text().copy(fontWeight = FontWeight.Bold, fontSize = 17.sp),
        titleSmall = titleSmall.text().copy(fontWeight = FontWeight.Bold, fontSize = 15.sp),
        bodyLarge = bodyLarge.text(), bodyMedium = bodyMedium.text(), bodySmall = bodySmall.text(),
        labelLarge = labelLarge.text().copy(fontWeight = FontWeight.SemiBold, fontSize = 15.sp),
        labelMedium = labelMedium.text(), labelSmall = labelSmall.text(),
    )
}

/** Material's colours, from the [Palette] at heat [h]. */
private fun colors(h: Float) = Palette.at(h) { scheme() }

private fun scheme() = (if (Palette.background.luminance() > 0.5f) lightColorScheme() else darkColorScheme()).copy(
    primary = Palette.accent,
    onPrimary = Palette.onAccent,
    primaryContainer = Palette.mix(0xFFD3CEDF, 0xFF47425A, 0xFF5A1C0E),
    onPrimaryContainer = Palette.mix(0xFF2E2A38, 0xFFDCD8E4, 0xFFFFDCCF),
    secondary = Palette.accent,
    onSecondary = Palette.onAccent,
    secondaryContainer = Palette.mix(0xFFD3CEDF, 0xFF47425A, 0xFF5A1C0E),
    onSecondaryContainer = Palette.mix(0xFF2E2A38, 0xFFDCD8E4, 0xFFFFDCCF),
    background = Palette.background,
    onBackground = Palette.ink,
    surface = Palette.card,
    onSurface = Palette.ink,
    surfaceVariant = Palette.mix(0xFFDAD6E3, 0xFF35313E, 0xFF34100C),
    onSurfaceVariant = Palette.inkSoft,
    // Every container step is drawn from the palette, so no sheet, menu or tooltip falls back to
    // Material's own colours.
    surfaceContainerLowest = Palette.background,
    surfaceContainerLow = Palette.floor,
    surfaceContainer = Palette.card,
    surfaceContainerHigh = Palette.card,
    surfaceContainerHighest = Palette.mix(0xFFE9E6EE, 0xFF38343F, 0xFF38120D),
    surfaceDim = Palette.background,
    surfaceBright = Palette.mix(0xFFF6F4F9, 0xFF3B3745, 0xFF45170F),
    surfaceTint = Palette.accent,
    // Tooltips: the page, inverted.
    inverseSurface = Palette.ink,
    inverseOnSurface = Palette.background,
    inversePrimary = Palette.mix(0xFFF1EFF8, 0xFF4B455A, 0xFF9A2E10),
    scrim = Color.Black,
    outline = Palette.presentEdge,
    outlineVariant = Palette.mix(0xFFCBC5D6, 0xFF423E4D, 0xFF45170F),
    // Errors take the board's red for a threat, so the app has one red, not two.
    error = Palette.threat,
    onError = Palette.onThreat,
)

/** Nearly square, like the squares of a board. */
private val shapes = Shapes(
    small = RoundedCornerShape(3.dp),
    medium = RoundedCornerShape(4.dp),
    large = RoundedCornerShape(6.dp),
    extraLarge = RoundedCornerShape(6.dp),
)

/** True when the user has turned off system animations ("Remove animations" in Accessibility). */
val LocalReducedMotion = compositionLocalOf { false }

/** OpenType tabular numerals so live clocks, counters and indices never horizontally jitter. */
internal const val TABULAR_NUMS = "tnum"

@Composable
fun MultiverseChessTheme(content: @Composable () -> Unit) {
    // Material's colours change once, halfway into the Inferno or out, rather than on every frame
    // of the passage; the board and the Inferno follow the Palette as it blends.
    val reducedMotion = rememberReducedMotion()
    val hot by remember { derivedStateOf { Palette.heat >= 0.5f } }
    val scheme = remember(hot, Palette.dark) { colors(if (hot) 1f else 0f) }
    CompositionLocalProvider(LocalReducedMotion provides reducedMotion) {
        MaterialTheme(colorScheme = scheme, typography = Typography().madness(), shapes = shapes, content = content)
    }
}

/** How the app looks outside the Inferno, as chosen in the menu. */
enum class Appearance(val displayName: String) {
    SYSTEM("Same as this device"),
    LIGHT("Light"),
    DARK("Dark"),
    ;

    fun isDark(systemDark: Boolean): Boolean = when (this) {
        SYSTEM -> systemDark
        LIGHT -> false
        DARK -> true
    }
}
