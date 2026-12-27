package com.andreaserick.multiversechess.ui

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.Outcome
import com.andreaserick.multiversechess.engine.PieceType
import com.andreaserick.multiversechess.engine.Pos
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.WaitingSoul
import com.andreaserick.multiversechess.engine.winnerOrNull
import kotlin.math.min

/**
 * The Inferno: the player's taken pieces, and a puzzle ("trial") to solve for the one chosen. The
 * clock counts down while it's the player's turn on the board.
 */
@Composable
fun InfernoScreen(
    side: Side,
    /** The other player, by name online and by side otherwise. */
    opponent: String,
    souls: List<WaitingSoul>,
    chosen: Int?,
    trial: GameSession?,
    checking: Boolean,
    seconds: Int,
    /** Whether the clock is running: it's the player's turn on the board. */
    clockRunning: Boolean,
    notice: String?,
    /** How the game ended while the player was here, until they go back. */
    ended: Outcome?,
    onChoose: (Int) -> Unit,
    onTap: (Pos) -> Unit,
    onSubmit: () -> Unit,
    onUndo: () -> Unit,
    onRestart: () -> Unit,
    onSkip: () -> Unit,
    onNext: () -> Unit,
    onLeave: () -> Unit,
    /** Whether it's on screen: it only animates then. */
    active: Boolean,
    modifier: Modifier = Modifier,
    /** Where the view of the trial is; given by a test that looks into it. */
    camera: CameraState = remember { CameraState() },
) {
    var showHint by remember { mutableStateOf(false) }
    val messages = remember { CardMessages() }
    val haptics = LocalHapticFeedback.current
    val reducedMotion = LocalReducedMotion.current
    val windowFocused = LocalWindowInfo.current.isWindowFocused
    val comfortableSquare = with(LocalDensity.current) { COMFORTABLE_SQUARE.toPx() }
    val roomySquare = with(LocalDensity.current) { ROOMY_SQUARE.toPx() }
    // Seconds, for the fire and smoke; only read while drawing, paused when occluded or reduced-motion.
    val time = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(active, reducedMotion, windowFocused) {
        if (!active || reducedMotion || !windowFocused) return@LaunchedEffect
        var lastNanos = withFrameNanos { it }
        while (true) {
            withFrameNanos { nanos ->
                val dt = min((nanos - lastNanos) / 1e9f, 0.1f).coerceAtLeast(0f)
                lastNanos = nanos
                time.floatValue += dt
            }
        }
    }

    // Frame each new trial, and again whenever it starts over.
    val trialStart = trial?.state?.takeIf { it.turnMoves.isEmpty() }?.timelines
    LaunchedEffect(trial?.mode?.puzzle?.id, trialStart, camera.viewSize) {
        val state = trial?.state ?: return@LaunchedEffect
        if (trialStart != null || !camera.initialized) camera.focus(state.focusArea(), resetZoom = true, comfortableSquare, maxSquare = roomySquare)
    }
    // News from the board is felt as well as read.
    LaunchedEffect(notice, ended) {
        if (active && (notice != null || ended != null)) haptics.performHapticFeedback(HapticFeedbackType.LongPress)
    }

    BoxWithConstraints(
        modifier
            .fillMaxSize()
            // Touches that land on nothing here (while a trial is forged, say) stop here rather than
            // reaching the board behind.
            .pointerInput(Unit) { awaitPointerEventScope { while (true) awaitPointerEvent() } },
    ) {
        // A little room between the card and what the camera frames above it.
        val coveredGap = with(LocalDensity.current) { 16.dp.toPx() }
        // Held sideways, the trial's card sits in the bottom corner, as the board's does.
        val docked = cardDocks(maxWidth, maxHeight)
        val compact = compactDock(maxWidth, maxHeight)
        // A navigation bar or cutout at the side pushes a docked phone's card further in.
        val sideInset = if (compact) WindowInsets.safeDrawing.getRight(LocalDensity.current, LocalLayoutDirection.current) else 0
        val leftInset = if (compact) WindowInsets.safeDrawing.getLeft(LocalDensity.current, LocalLayoutDirection.current) else 0
        val enlarged = compact && LocalDensity.current.fontScale > 1f
        // Wide enough (a tablet, or a phone held sideways) for the clock and the souls to share the
        // title's row, leaving more of the height for the trial. They have what that row's buttons
        // and title leave, and take a row of their own if that's too little, as with large text.
        val density = LocalDensity.current
        val rowInsets = with(density) {
            (WindowInsets.safeDrawing.getLeft(this, LocalLayoutDirection.current) + WindowInsets.safeDrawing.getRight(this, LocalLayoutDirection.current)).toDp()
        }
        val soulsRoom = maxWidth - rowInsets - TITLE_ROW_REST - TITLE_ROOM * density.fontScale
        val wide = (maxWidth >= 840.dp || docked) && soulsRoom >= SOULS_ROOM * density.fontScale
        // On a docked phone with a row of their own, they keep to the left of a card that reaches up
        // past it, if there's the room. In a window no wider than an upright phone (half of a split
        // screen) there isn't: the card stays under them, and where the height is too little for
        // that as well, the title gives them its place.
        val besideCard = maxWidth - rowInsets - CARD_COLUMN
        val leastSoulsRoom = CLOCK_AND_SOUL + CLOCK_AND_SOUL_TEXT * density.fontScale
        val pastSouls = enlarged && !wide && besideCard >= leastSoulsRoom
        val titled = !compact || wide || pastSouls || with(density) {
            val rows = TITLE_AND_CLOCK + TITLE_AND_CLOCK_TEXT * fontScale
            val card = LEAST_CARD + LEAST_CARD_TEXT * fontScale
            maxHeight - (WindowInsets.safeDrawing.getTop(this) + WindowInsets.safeDrawing.getBottom(this)).toDp() >= rows + card
        }
        // A friend's long name widens the clock while they play. Where it and a whole soul beside
        // it can then be too wide, both scroll, whoever's turn it is.
        val besideButtons = maxWidth - rowInsets - TITLE_ROW_BUTTONS
        val clockAndSoul = clockWidth(opponent) + SOUL + SOUL_TEXT * density.fontScale
        // With large text a phone held sideways needs all the height under the title's row: a
        // docked card covers no board.
        var titleHeight by remember { mutableIntStateOf(0) }
        var rowsHeight by remember { mutableIntStateOf(0) }
        val cardMaxHeight = with(density) {
            val screen = maxHeight - WindowInsets.safeDrawing.getBottom(this).toDp()
            val underTitle = screen - WindowInsets.safeDrawing.getTop(this).toDp() - TOP_PADDING - titleHeight.toDp() - 24.dp
            when {
                !compact -> maxHeight * 0.45f
                !titled || (enlarged && (wide || pastSouls)) -> underTitle
                wide -> maxHeight * 0.55f
                // The rows' own height ends in as much space as there is around the card.
                else -> minOf(maxHeight * 0.55f, screen - rowsHeight.toDp())
            }.coerceAtLeast(0.dp)
        }
        // What the card covers, for the camera: the whole bottom, or when docked only its corner
        // (the card and the 12 dp around it), so boards can use the full height beside it.
        val cardMargin = with(LocalDensity.current) { 24.dp.toPx() }
        var bottomBand by remember { mutableIntStateOf(0) }
        var cardWidth by remember { mutableIntStateOf(0) }
        // Told as the card is measured, so the camera knows before it first frames the boards,
        // and again when the screen turns (docking can change without the card's height changing).
        fun reportCovered() {
            camera.coveredLeft = leftInset.toFloat()
            camera.coveredBottom = if (docked) 0f else bottomBand + coveredGap
            camera.coveredCornerHeight = if (docked) bottomBand + coveredGap else 0f
            camera.coveredCornerWidth = if (docked) cardWidth + cardMargin + coveredGap + sideInset else 0f
        }
        LaunchedEffect(docked, sideInset, leftInset) { reportCovered() }
        // Turned end for end, only the insets change: frame again, or the board stays under the cutout.
        var framed by remember { mutableStateOf(Triple(camera.viewSize, leftInset, sideInset)) }
        LaunchedEffect(camera.viewSize, leftInset, sideInset) {
            val (size, left, right) = framed
            framed = Triple(camera.viewSize, leftInset, sideInset)
            if (size != camera.viewSize || (left == leftInset && right == sideInset)) return@LaunchedEffect
            val state = trial?.state ?: return@LaunchedEffect
            camera.focus(state.focusArea(), minSquare = comfortableSquare, maxSquare = roomySquare)
        }
        InfernoDepths({ time.floatValue }, { camera.offset }, Modifier.fillMaxSize())
        if (trial != null) {
            // On a layer of its own, so the fire moving behind and in front doesn't redraw the boards.
            MultiverseView(trial, camera, onTap, Modifier.fillMaxSize().graphicsLayer(), backdrop = {})
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                if (active) Spiral(size = 40.dp)
                Spacer(Modifier.size(12.dp))
                Text("Forging a trial…", color = Palette.inkSoft)
            }
        }
        InfernoAtmosphere({ time.floatValue }, Modifier.fillMaxSize())

        // Top: the way back, the clock, and the souls waiting here.
        Column(
            Modifier
                .fillMaxWidth()
                .onSizeChanged {
                    camera.coveredTop = it.height.toFloat()
                    rowsHeight = it.height
                }
                .background(
                    Brush.verticalGradient(
                        0f to Palette.background.copy(alpha = 0.97f),
                        0.75f to Palette.background.copy(alpha = 0.88f),
                        1f to Palette.background.copy(alpha = 0f),
                    ),
                )
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = 12.dp, end = 12.dp, top = TOP_PADDING, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            @Composable
            fun clockAndSouls(modifier: Modifier, room: Dp) {
                val together = room < clockAndSoul
                val scroll = Modifier.horizontalScroll(rememberScrollState())
                Row(if (together) modifier.then(scroll) else modifier, verticalAlignment = Alignment.CenterVertically) {
                    HellClock(seconds, clockRunning, opponent, active)
                    Spacer(Modifier.width(8.dp))
                    Row(
                        if (together) Modifier else Modifier.weight(1f, fill = false).then(scroll),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        for (soul in souls) SoulChip(soul, selected = soul.index == chosen, onClick = { onChoose(soul.index) })
                    }
                }
            }
            Row(
                Modifier.onSizeChanged { titleHeight = it.height },
                verticalAlignment = Alignment.CenterVertically,
            ) {
                ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "Back to the board", onLeave)
                Spacer(Modifier.width(12.dp))
                if (titled) {
                    Column(Modifier.weight(1f)) {
                        GlowingTitle("The Inferno") { time.floatValue }
                        Text(
                            "Abandon all hope, ye who enter here",
                            style = MaterialTheme.typography.bodySmall,
                            fontStyle = FontStyle.Italic,
                            color = Palette.inkSoft,
                            maxLines = 2,
                        )
                    }
                } else {
                    clockAndSouls(Modifier.weight(1f), room = besideButtons)
                }
                if (wide) {
                    Spacer(Modifier.width(16.dp))
                    clockAndSouls(Modifier.widthIn(max = minOf(560.dp, soulsRoom)), room = soulsRoom)
                }
                if (trial != null) {
                    Spacer(Modifier.width(8.dp))
                    ToolButton(
                        Icons.Filled.Refresh,
                        "Start the trial over",
                        onRestart,
                        enabled = !checking && trial.state.turnMoves.isNotEmpty() && trial.outcome == Outcome.Ongoing,
                    )
                    Spacer(Modifier.width(8.dp))
                    ToolButton(Icons.Filled.Info, "Hint", { showHint = true })
                }
            }
            // Where the card reaches up past this row, the souls keep to the left of it.
            if (titled && !wide) clockAndSouls(if (pastSouls) Modifier.widthIn(max = besideCard) else Modifier.fillMaxWidth(), room = if (pastSouls) besideCard else Dp.Infinity)
        }

        // Bottom: the trial's status and controls.
        Box(
            Modifier
                .align(if (docked) Alignment.BottomEnd else Alignment.BottomCenter)
                .fillMaxWidth()
                .onSizeChanged {
                    bottomBand = it.height
                    reportCovered()
                }
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal))
                .padding(12.dp),
            contentAlignment = if (docked) Alignment.BottomEnd else Alignment.BottomCenter,
        ) {
            // At most a little under half the screen, so the souls and the trial stay in view; the
            // news scrolls, and the buttons stay in reach.
            PlainCard(Modifier.widthIn(max = if (compact) 360.dp else if (docked) 460.dp else 560.dp).fillMaxWidth().onSizeChanged {
                cardWidth = it.width
                reportCovered()
            }.heightIn(max = cardMaxHeight)) {
                val soul = souls.firstOrNull { it.index == chosen }
                val passed = trial?.outcome is Outcome.Checkmate
                TurnCard(
                    wraps = compact,
                    maxHeight = cardMaxHeight,
                    messages = messages,
                    news = {
                        LingeringText(notice, messages.announce(notice)) {
                            Text(it, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Palette.flame)
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            if (checking) {
                                Spiral(size = 16.dp)
                                Spacer(Modifier.width(10.dp))
                            }
                            Column(Modifier.weight(1f)) {
                                Text(
                                    when {
                                        checking -> "Judging your answer…"
                                        passed -> "Trial passed"
                                        soul != null -> "Trial for your ${soul.soul.type.displayName.lowercase()}"
                                        else -> "A trial"
                                    },
                                    style = MaterialTheme.typography.titleMedium,
                                )
                                Text(
                                    when {
                                        soul != null && !passed -> "${soul.solved} of ${soul.soul.trials} passed · White to move, checkmate in one turn"
                                        else -> "White to move: checkmate in one turn"
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Palette.inkSoft,
                                )
                            }
                        }
                        val message = trial?.message?.takeIf { !passed }?.let(::forDevice)
                        LingeringText(message, messages.announce(message, messages.asked, awaited = checking)) {
                            Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                        }
                    },
                ) {
                    TurnButtons(wraps = compact, spacing = if (compact) 8.dp else 12.dp) {
                        if (passed) {
                            if (souls.any { !it.free }) {
                                SecondaryButton(onClick = onLeave, modifier = if (enlarged) Modifier else Modifier.weight(1f)) { Text("To the board", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                                PrimaryButton(onClick = onNext, modifier = Modifier.weight(1.2f).wordsWide(compact)) { Text("Next trial", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                            } else {
                                PrimaryButton(onClick = onLeave, modifier = Modifier.weight(1f).wordsWide(compact)) { Text("Back to the board") }
                            }
                        } else {
                            // Setting the trial aside is kept away from End turn, at the far end; the main
                            // action gets the most room, so it never shrinks to a letter in large text.
                            // In a phone's narrow docked card these two take what their words need.
                            SecondaryButton(onClick = onSkip, enabled = !checking, modifier = if (compact) Modifier else Modifier.weight(1f)) {
                                Text("New trial", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            SecondaryButton(onClick = onUndo, enabled = trial?.previous != null && !checking, modifier = if (compact) Modifier else Modifier.weight(0.8f)) {
                                Text("Undo", maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            PrimaryButton(
                                onClick = {
                                    messages.ask()
                                    onSubmit()
                                },
                                enabled = trial != null && trial.state.canSubmit && !checking,
                                modifier = Modifier.weight(1.4f).wordsWide(compact),
                            ) { Text("End turn", maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis) }
                        }
                    }
                }
            }
        }
    }

    if (showHint && trial?.mode?.puzzle != null) {
        AlertDialog(
            onDismissRequest = { showHint = false },
            confirmButton = { TextButton(onClick = { showHint = false }) { Text("Got it") } },
            title = { Text("Hint") },
            text = { Text(trial.mode.puzzle!!.hint, Modifier.verticalScroll(rememberScrollState())) },
        )
    }

    if (ended != null) {
        val won = ended.winnerOrNull == side
        AlertDialog(
            onDismissRequest = onLeave,
            confirmButton = { TextButton(onClick = onLeave) { Text("Back to the board") } },
            icon = {
                val disc = when {
                    won -> Palette.accent
                    ended == Outcome.Stalemate -> Palette.inkSoft
                    else -> Palette.threat
                }
                Box(Modifier.size(52.dp).background(disc, MaterialTheme.shapes.medium), contentAlignment = Alignment.Center) {
                    Icon(FlameIcon, contentDescription = null, tint = Palette.onAccent, modifier = Modifier.size(30.dp))
                }
            },
            title = { Text(if (won) "You won" else if (ended == Outcome.Stalemate) "Stalemate" else "You lost") },
            text = {
                Text(
                    when (ended) {
                        is Outcome.Checkmate ->
                            if (won) "While you were in the Inferno, the game ended: $opponent has no legal turn."
                            else "While you were in the Inferno, $opponent checkmated you."
                        is Outcome.Resignation ->
                            if (won) "While you were in the Inferno, $opponent resigned."
                            else "While you were in the Inferno, the game was resigned."
                        Outcome.Stalemate -> "While you were in the Inferno, the game ended in stalemate."
                        Outcome.Ongoing -> ""
                    },
                )
            },
        )
    }
}

/** What the top row of the Inferno takes beside the souls and the title: padding, gaps and three buttons. */
private val TITLE_ROW_REST = 212.dp

/** The least the title is left, and the least the clock and souls make do with, at ordinary text size. */
private val TITLE_ROOM = 160.dp
private val SOULS_ROOM = 180.dp

/** The space over the Inferno's top row, under the status bar. */
private val TOP_PADDING = 8.dp

/** What a docked phone's card takes of the width: itself, the space around it and the row's start. */
private val CARD_COLUMN = 384.dp

/** The width of the clock and one soul side by side: what stays the same, and what grows with the text. */
private val CLOCK_AND_SOUL = 60.dp
private val CLOCK_AND_SOUL_TEXT = 74.dp

/** The same for one soul and the gap before it. */
private val SOUL = 44.dp
private val SOUL_TEXT = 19.dp

/** What the top row takes beside the clock and the souls, where they have the title's place. */
private val TITLE_ROW_BUTTONS = 196.dp

/** The same for the height of the title's row and the clock's under it. */
private val TITLE_AND_CLOCK = 34.dp
private val TITLE_AND_CLOCK_TEXT = 84.dp

/** And for the least height a docked card is of use in, with the space around it: two lines over a row of buttons. */
private val LEAST_CARD = 86.dp
private val LEAST_CARD_TEXT = 60.dp

/** Never narrower than its words where the buttons can take another row ([wraps]). */
private fun Modifier.wordsWide(wraps: Boolean) = if (wraps) width(IntrinsicSize.Max) else this

/** How narrow and how wide the clock can be, and the space beside its words. */
private val CLOCK_WIDTHS = 76.dp..140.dp
private val CLOCK_PADDING = 12.dp

/** The clock's width at its widest in this game, whoever's turn it is. */
@Composable
private fun clockWidth(opponent: String): Dp {
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    val (time, turn) = MaterialTheme.typography.titleMedium to MaterialTheme.typography.labelSmall
    return remember(opponent, density, measurer, time, turn) {
        val words = listOf("Paused" to time, "your turn" to turn, "$opponent's turn" to turn)
        val widest = words.maxOf { (text, style) -> measurer.measure(text, style, maxLines = 1).size.width }
        with(density) { widest.toDp() + CLOCK_PADDING * 2 }.coerceIn(CLOCK_WIDTHS)
    }
}

/**
 * Time left in the Inferno; paused, with whose turn it is, while the opponent plays. Low on time,
 * it pulses red, only while on screen ([active]); the digits stay light, to read at a glance.
 */
@Composable
private fun HellClock(seconds: Int, running: Boolean, opponent: String, active: Boolean) {
    val low = running && seconds <= 15
    val reducedMotion = LocalReducedMotion.current
    val pulse = if (!low || reducedMotion || !active) null else rememberInfiniteTransition(label = "clock").animateFloat(
        initialValue = 1f,
        targetValue = 0.45f,
        animationSpec = infiniteRepeatable(tween(500), RepeatMode.Reverse),
        label = "pulse",
    )
    val shape = RoundedCornerShape(4.dp)
    val fill = if (low) Palette.threat else Palette.card
    Surface(
        shape = shape,
        color = Color.Transparent,
        border = BorderStroke(1.dp, if (low) Palette.threat else Palette.presentEdge),
        // The pulse is read while drawing, so it doesn't recompose the clock on every frame.
        modifier = Modifier
            .widthIn(min = CLOCK_WIDTHS.start, max = CLOCK_WIDTHS.endInclusive)
            .drawBehind {
                drawRect(if (low) fill.copy(alpha = 0.25f + 0.25f * (pulse?.value ?: 1f)) else fill)
            },
    ) {
        Column(Modifier.padding(horizontal = CLOCK_PADDING, vertical = 6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                if (running) String.format(java.util.Locale.US, "%d:%02d", seconds / 60, seconds % 60) else "Paused",
                style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = TABULAR_NUMS),
                color = Palette.ink,
                maxLines = 1,
            )
            Text(
                if (running) "your turn" else "$opponent's turn",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.inkSoft,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** A taken piece, with a pip for each trial: lit once passed. */
@Composable
private fun SoulChip(soul: WaitingSoul, selected: Boolean, onClick: () -> Unit) {
    val name = soul.soul.type.displayName.lowercase()
    Surface(
        selected = selected,
        onClick = onClick,
        enabled = !soul.free,
        modifier = Modifier.clearAndSetSemantics {
            contentDescription = if (soul.free) "Your $name, free" else "Your $name, ${soul.solved} of ${soul.soul.trials} trials passed"
            this.selected = selected
            role = Role.Tab
            if (!soul.free) onClick(label = "Seek this piece") { onClick(); true }
        },
        shape = RoundedCornerShape(4.dp),
        color = if (selected) Palette.accent.copy(alpha = 0.22f) else Palette.card,
        border = BorderStroke(if (selected) 2.dp else 1.dp, if (selected) Palette.accent else Palette.presentEdge),
    ) {
        Row(Modifier.padding(start = 10.dp, end = 12.dp, top = 4.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(pieceSymbol(soul.soul.type), style = MaterialTheme.typography.titleLarge, color = Palette.ink)
            Spacer(Modifier.width(6.dp))
            if (soul.free) {
                Text("Free", style = MaterialTheme.typography.labelMedium, color = Palette.flame)
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                    repeat(soul.soul.trials) { i ->
                        Box(
                            Modifier
                                .size(8.dp)
                                .background(if (i < soul.solved) Palette.flame else Color.Transparent, RoundedCornerShape(1.dp))
                                .border(1.dp, if (i < soul.solved) Palette.flame else Palette.inkSoft, RoundedCornerShape(1.dp)),
                        )
                    }
                }
            }
        }
    }
}

/** A piece's symbol for text: the solid chess symbol, in the pieces' font, or a fairy piece's letter. */
internal fun pieceSymbol(type: PieceType): AnnotatedString {
    val symbol = when (type) {
        PieceType.KING -> "♚︎"
        PieceType.QUEEN -> "♛︎"
        PieceType.ROOK -> "♜︎"
        PieceType.BISHOP -> "♝︎"
        PieceType.KNIGHT -> "♞︎"
        PieceType.PAWN -> "♟︎"
        else -> type.letter.toString()
    }
    return AnnotatedString(symbol, SpanStyle(fontFamily = PieceFont))
}
