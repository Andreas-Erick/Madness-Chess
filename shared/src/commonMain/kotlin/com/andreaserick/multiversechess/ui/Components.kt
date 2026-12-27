package com.andreaserick.multiversechess.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.PlainTooltip
import androidx.compose.material3.TooltipAnchorPosition
import androidx.compose.material3.TooltipBox
import androidx.compose.material3.TooltipDefaults
import androidx.compose.material3.rememberTooltipState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.andreaserick.multiversechess.engine.Side
import kotlin.math.abs
import kotlin.math.roundToInt

/** Buttons are nearly square, like the squares of a board. */
private val ButtonShape = RoundedCornerShape(4.dp)
private val ButtonPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp)

/** The outline of every secondary control. */
private val controlBorder: BorderStroke @Composable get() = BorderStroke(1.5.dp, Palette.controlEdge)

/**
 * Presses in slightly while held, like a key, for buttons that share [interaction]. Applied in
 * the draw phase, so it never recomposes; still when animations are off.
 */
@Composable
internal fun Modifier.pressScale(interaction: InteractionSource): Modifier {
    val pressed by interaction.collectIsPressedAsState()
    val reduced = LocalReducedMotion.current
    val scale by animateFloatAsState(if (pressed && !reduced) 0.975f else 1f, tween(90), label = "press")
    return graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

/**
 * Whether this has the focus and the player is using a keyboard. On a PC, buttons take the focus from
 * a mouse too, but only someone using the keyboard needs to see where it is.
 */
@Composable
internal fun InteractionSource.showsFocusAsState(): State<Boolean> {
    val focused = collectIsFocusedAsState()
    val input = LocalInputModeManager.current
    return remember(focused, input) { derivedStateOf { focused.value && input.inputMode == InputMode.Keyboard } }
}

/**
 * A blue ring while a keyboard has moved focus to the control, so someone using a tablet with a
 * keyboard can see where Tab and Enter will act; the default focus tint barely shows on these colours.
 */
private val focusRing: BorderStroke @Composable get() = BorderStroke(3.dp, Palette.selection.copy(alpha = 1f))

/** The main call to action: a filled button. */
@Composable
fun PrimaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.showsFocusAsState()
    Button(
        onClick = onClick,
        modifier = modifier.pressScale(interaction),
        border = if (focused) focusRing else null,
        enabled = enabled,
        shape = ButtonShape,
        contentPadding = ButtonPadding,
        // Disabled, it stays opaque, and its label keeps enough contrast to say what it will do.
        colors = ButtonDefaults.buttonColors(
            containerColor = Palette.accent,
            disabledContainerColor = MaterialTheme.colorScheme.primaryContainer,
            disabledContentColor = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.62f),
        ),
        elevation = ButtonDefaults.buttonElevation(defaultElevation = 0.dp, pressedElevation = 0.dp),
        interactionSource = interaction,
        content = content,
    )
}

/** A secondary action: the card's colour, outlined. */
@Composable
fun SecondaryButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.showsFocusAsState()
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.pressScale(interaction),
        enabled = enabled,
        shape = ButtonShape,
        contentPadding = ButtonPadding,
        interactionSource = interaction,
        border = when {
            focused -> focusRing
            enabled -> controlBorder
            else -> BorderStroke(1.5.dp, Palette.controlEdge.copy(alpha = 0.25f))
        },
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = Palette.card,
            contentColor = Palette.ink,
            disabledContainerColor = Palette.card.copy(alpha = 0.6f),
            disabledContentColor = Palette.ink.copy(alpha = 0.45f),
        ),
        content = content,
    )
}

/** A square button floating over the multiverse, for navigation and tools. [selected] fills it, for toggles. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ToolButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    selected: Boolean = false,
) {
    val tint = when {
        selected -> Palette.onAccent
        enabled -> Palette.ink
        else -> Palette.ink.copy(alpha = 0.3f)
    }
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.showsFocusAsState()
    // Held (or hovered with a mouse), it says what it does: the icon alone is seldom enough for someone new.
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(contentDescription) } },
        state = rememberTooltipState(),
        modifier = modifier,
    ) {
        Surface(
            onClick = onClick,
            enabled = enabled,
            modifier = Modifier.size(48.dp),
            shape = ButtonShape,
            color = if (selected) Palette.accent else Palette.card,
            contentColor = tint,
            border = when {
                focused -> focusRing
                selected -> BorderStroke(1.5.dp, Palette.accent)
                else -> controlBorder
            },
            interactionSource = interaction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription, tint = tint)
            }
        }
    }
}

/**
 * A column of tools joined in one block, for controls that belong together (the ways of viewing
 * the multiverse), so they read as one choice rather than a stack of separate buttons.
 */
@Composable
fun ToolRail(modifier: Modifier = Modifier, content: @Composable ColumnScope.() -> Unit) {
    Surface(
        modifier = modifier.width(48.dp),
        shape = ButtonShape,
        color = Palette.card,
        border = controlBorder,
    ) {
        Column(
            Modifier.padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(4.dp),
            content = content,
        )
    }
}

/** A faint line between groups in a [ToolRail]. */
@Composable
fun RailDivider() {
    Box(Modifier.width(22.dp).height(1.dp).background(Palette.presentEdge))
}

/**
 * One tool in a [ToolRail]. [selected] is null for an action, and true or false for a view that
 * can be turned on and off: on, it's filled in.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RailButton(icon: ImageVector, contentDescription: String, onClick: () -> Unit, selected: Boolean? = null) {
    val on = selected == true
    val tint = if (on) Palette.onAccent else Palette.ink
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.showsFocusAsState()
    TooltipBox(
        positionProvider = TooltipDefaults.rememberTooltipPositionProvider(TooltipAnchorPosition.Below),
        tooltip = { PlainTooltip { Text(contentDescription) } },
        state = rememberTooltipState(),
    ) {
        Surface(
            onClick = onClick,
            modifier = Modifier
                .size(40.dp)
                .then(if (selected != null) Modifier.semantics { this.selected = on } else Modifier),
            shape = ButtonShape,
            color = if (on) Palette.accent else Color.Transparent,
            contentColor = tint,
            border = if (focused) focusRing else null,
            interactionSource = interaction,
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(icon, contentDescription, tint = tint, modifier = Modifier.size(22.dp))
            }
        }
    }
}

/** Four corner brackets: "show everything". Drawn here since only the core icon set is bundled. */
val OverviewIcon: ImageVector = ImageVector.Builder("Overview", 24.dp, 24.dp, 24f, 24f).apply {
    path(fill = SolidColor(Color.Black)) {
        // Each corner is an L, 2 units thick and 6 long.
        for ((x, y, dx, dy) in listOf(listOf(3f, 3f, 1f, 1f), listOf(21f, 3f, -1f, 1f), listOf(21f, 21f, -1f, -1f), listOf(3f, 21f, 1f, -1f))) {
            moveTo(x, y)
            lineTo(x + 6 * dx, y)
            lineTo(x + 6 * dx, y + 2 * dy)
            lineTo(x + 2 * dx, y + 2 * dy)
            lineTo(x + 2 * dx, y + 6 * dy)
            lineTo(x, y + 6 * dy)
            close()
        }
        // A small board in the middle.
        moveTo(9f, 9f)
        lineTo(15f, 9f)
        lineTo(15f, 15f)
        lineTo(9f, 15f)
        close()
    }
}.build()

/** Three boards in a row: one timeline through time. */
val HistoryIcon: ImageVector = boardsIcon("History", horizontal = true)

/** Three boards in a column: one moment across timelines. */
val ParallelIcon: ImageVector = boardsIcon("Parallel", horizontal = false)

/** One line parting into two, each ending in a dot: a piece splitting into halves. */
val SplitIcon: ImageVector = ImageVector.Builder("Split", 24.dp, 24.dp, 24f, 24f).apply {
    path(stroke = SolidColor(Color.Black), strokeLineWidth = 2f) {
        moveTo(2f, 12f)
        lineTo(8f, 12f)
        curveTo(12f, 12f, 11f, 6f, 16f, 6f)
        moveTo(8f, 12f)
        curveTo(12f, 12f, 11f, 18f, 16f, 18f)
    }
    path(fill = SolidColor(Color.Black)) {
        for (y in floatArrayOf(6f, 18f)) {
            moveTo(15.5f, y)
            arcToRelative(3f, 3f, 0f, true, true, 6f, 0f)
            arcToRelative(3f, 3f, 0f, true, true, -6f, 0f)
            close()
        }
    }
}.build()

private fun boardsIcon(name: String, horizontal: Boolean): ImageVector =
    ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply {
        path(fill = SolidColor(Color.Black)) {
            for (i in 0 until 3) {
                val (x, y) = if (horizontal) 1.5f + i * 7.5f to 8.5f else 8.5f to 1.5f + i * 7.5f
                moveTo(x, y)
                lineTo(x + 6f, y)
                lineTo(x + 6f, y + 6f)
                lineTo(x, y + 6f)
                close()
            }
        }
    }.build()

/** A small disc in a side's colour, used next to "White to move" and in move lists. */
@Composable
fun SideDisc(side: Side, modifier: Modifier = Modifier, size: Dp = 14.dp) {
    Box(
        modifier
            .size(size)
            .background(if (side == Side.WHITE) Color.White else Palette.pieceDark, CircleShape)
            .border(1.5.dp, Palette.inkSoft, CircleShape),
    )
}

/** A card resting on what's behind it. */
@Composable
fun PlainCard(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(
        modifier = modifier.shadow(8.dp, MaterialTheme.shapes.large),
        shape = MaterialTheme.shapes.large,
        color = Palette.card,
        border = BorderStroke(1.dp, Palette.cardEdge),
        content = content,
    )
}

/** A confirm button for something that can't be taken back: resigning, discarding, deleting. */
@Composable
fun DestructiveTextButton(text: String, onClick: () -> Unit) {
    TextButton(onClick = onClick, colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)) { Text(text) }
}

/**
 * Shows [content] for [text] while there is one, expanding in and folding away. The last text
 * stays for the folding, rather than vanishing first and leaving an empty box to close.
 */
@Composable
fun LingeringText(text: String?, modifier: Modifier = Modifier, content: @Composable (String) -> Unit) {
    val last = remember { arrayOf(text.orEmpty()) }
    if (text != null) last[0] = text
    val reduced = LocalReducedMotion.current
    AnimatedVisibility(
        visible = text != null,
        modifier = modifier,
        enter = if (reduced) EnterTransition.None else expandVertically() + fadeIn(),
        exit = if (reduced) ExitTransition.None else shrinkVertically(tween(140)) + fadeOut(tween(110)),
    ) { content(last[0]) }
}

/** Whether a board's screen is held sideways, so its card sits in the bottom corner rather than over the board. */
internal fun cardDocks(width: Dp, height: Dp) = width > height && (width >= 700.dp || height < 480.dp)

/** Docked on a phone (a narrow or short screen), where the card must leave the board its room. */
internal fun compactDock(width: Dp, height: Dp) = cardDocks(width, height) && (width < 840.dp || height < 480.dp)

/** A docked card's width there: as on a phone held upright, and no narrower than its buttons' words need. */
internal fun compactCardWidth(width: Dp) = (width * 0.46f).coerceIn(320.dp, 360.dp)

/**
 * The row of a card's turn buttons. With [wraps] (a phone's narrow docked card), one that doesn't
 * fit, as with large text, takes another row instead of being cut.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun TurnButtons(wraps: Boolean, spacing: Dp, content: @Composable RowScope.() -> Unit) {
    if (wraps) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(spacing), verticalArrangement = Arrangement.spacedBy(spacing), itemVerticalAlignment = Alignment.CenterVertically) { content() }
    } else {
        Row(horizontalArrangement = Arrangement.spacedBy(spacing), verticalAlignment = Alignment.CenterVertically, content = content)
    }
}

/**
 * A card's news over its turn buttons, in a card no taller than [maxHeight]. The news scrolls and
 * the buttons stay put. Where that would leave less than two lines to read (with [wraps], a phone's
 * docked card, and large text), all of it scrolls, starting at the buttons.
 *
 * It rests at the top of the news, or at the buttons if they scroll too, and stays there as the
 * news changes; a new message is brought into view. Once the player has scrolled elsewhere it's
 * theirs, and nothing moves it until they come back, end their turn or ask something else
 * ([CardMessages.ask]).
 */
@Composable
internal fun TurnCard(
    wraps: Boolean,
    maxHeight: Dp,
    messages: CardMessages,
    news: @Composable ColumnScope.() -> Unit,
    buttons: @Composable () -> Unit,
) {
    var buttonsHeight by remember { mutableIntStateOf(0) }
    val pinned = !wraps || with(LocalDensity.current) {
        // The card's padding and the gap over the buttons come off its height too.
        (maxHeight - 38.dp).toPx() - buttonsHeight >= (MaterialTheme.typography.bodyMedium.lineHeight * 2).toPx()
    }
    val whole = rememberScrollState(Int.MAX_VALUE)
    val above = rememberScrollState()
    val scroll = if (pinned) above else whole
    // Where the card was last put, rather than scrolled to by the player.
    var placed by remember(scroll) { mutableIntStateOf(scroll.value) }
    val grace = with(LocalDensity.current) { 24.dp.roundToPx() }
    LaunchedEffect(scroll, grace) {
        var before: CardContent? = null
        var asked = messages.asked
        snapshotFlow {
            CardContent(scroll.maxValue, scroll.viewportSize, messages.latest, messages.latest?.top, messages.latest?.bottom, messages.arrivals) to
                (messages.asked to scroll.isScrollInProgress)
        }.collect { (now, player) ->
            val (asks, scrolling) = player
            // Under the player's finger, or not measured yet.
            if (scrolling || now.end == Int.MAX_VALUE) return@collect
            // They're done reading: this is as good a place as the card's own.
            if (asks != asked) placed = scroll.value
            asked = asks
            fun isAt(place: Int) = abs(scroll.value - place.coerceAtMost(now.end)) <= grace
            val old = before
            before = now
            // Judged by where the buttons were before the change, which has just moved them.
            val atRest = isAt(if (pinned) 0 else old?.end ?: now.end)
            val reading = old != null && !atRest && !isAt(placed)
            // A message that arrives while the player reads waits to be scrolled to, and one
            // they've scrolled back from has been seen.
            val seen = atRest && !isAt(placed) && now.arrivals == old?.arrivals
            if (reading || seen) messages.latest = null
            if (atRest) placed = scroll.value
            // Nothing new, or the first look at a card scrolled before the screen was last put away.
            if (now == old || reading || (old == null && pinned && now.message == null)) return@collect
            val target = messages.latest.let { message ->
                when {
                    message == null -> if (pinned) 0 else now.end
                    message.bottom == 0 -> return@collect
                    // As little of the way as shows all of it, or its start if it's too long.
                    pinned -> minOf(message.top, maxOf(0, message.bottom - now.height))
                    else -> minOf(message.top, now.end)
                }
            }
            placed = target
            if (scroll.value != target) scroll.scrollTo(target)
        }
    }
    Column(
        (if (pinned) Modifier else Modifier.verticalScroll(whole)).padding(horizontal = 18.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Column(
            if (pinned) Modifier.weight(1f, fill = false).verticalScroll(above) else Modifier,
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) { news() }
        Box(Modifier.onSizeChanged { buttonsHeight = it.height }) { buttons() }
    }
}

/** What of a [TurnCard] its place depends on: how far and through what height it scrolls, and the message to show. */
private data class CardContent(val end: Int, val height: Int, val message: CardMessages.Message?, val top: Int?, val bottom: Int?, val arrivals: Int)

/** The errors and notices among a [TurnCard]'s news, for the card to bring a new one into view. */
@Stable
internal class CardMessages {
    /** Where a message is in the news, in pixels. */
    @Stable
    class Message {
        var top by mutableIntStateOf(0)
        var bottom by mutableIntStateOf(0)
    }

    /** The last to arrive, until it's gone or the player has seen it. */
    var latest by mutableStateOf<Message?>(null)
    var arrivals by mutableIntStateOf(0)

    /** How often the player has asked for something that a message may answer. */
    var asked by mutableIntStateOf(0)
        private set

    /** The player ends their turn, or asks for a check: they're done reading, and see the answer. */
    fun ask() {
        asked++
    }

    /**
     * Announces [text] whenever it changes. The same text again is announced too, if it's an answer:
     * [question] says which one it is the answer to, once it's no longer [awaited]. The modifier
     * given goes on what shows it.
     */
    @Composable
    fun announce(text: String?, question: Int = 0, awaited: Boolean = false): Modifier {
        val message = remember { Message() }
        // What was announced last, and the question it answered.
        var announced by remember { mutableStateOf<Pair<String, Int>?>(null) }
        LaunchedEffect(text, question, awaited) {
            if (text != null) {
                if (announced?.first == text && (awaited || announced?.second == question)) return@LaunchedEffect
                announced = text to question
                latest = message
                arrivals++
            } else {
                announced = null
                if (latest === message) latest = null
            }
        }
        return Modifier.onPlaced {
            message.top = it.positionInParent().y.roundToInt()
            message.bottom = message.top + it.size.height
        }
    }
}
