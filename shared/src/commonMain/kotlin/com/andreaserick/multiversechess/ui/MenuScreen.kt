package com.andreaserick.multiversechess.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.toSize
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameKind
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.Mode
import com.andreaserick.multiversechess.engine.Notation
import com.andreaserick.multiversechess.engine.Side
import com.andreaserick.multiversechess.engine.Variant
import com.andreaserick.multiversechess.online.Ticket

/** Which page of the menu's card is showing. */
private enum class MenuPage { HOME, SINGLE, MULTI }

@Composable
fun MenuScreen(
    onStart: (GameMode) -> Unit,
    resumable: GameSession?,
    onContinue: () -> Unit,
    /** Throws away the game on offer under Continue game. */
    onDiscard: () -> Unit,
    onPuzzles: () -> Unit,
    puzzleProgress: String,
    canPlayOnline: Boolean,
    resumableOnline: Ticket?,
    onContinueOnline: () -> Unit,
    /** Forgets the online game on offer under Continue game with a friend. */
    onDiscardOnline: () -> Unit,
    playerName: String,
    aiName: String?,
    onAiSettings: () -> Unit,
    appearance: Appearance,
    onAppearance: (Appearance) -> Unit,
    onInvite: (Variant, Int?, Side, String, modes: Set<Mode>) -> Unit,
    onJoin: (String) -> Unit,
    modifier: Modifier = Modifier,
    /** A newcomer who has never ended a turn: offer a guided first game. */
    firstSteps: Boolean = false,
) {
    var page by rememberSaveable { mutableStateOf(MenuPage.HOME) }
    var showRules by remember { mutableStateOf(false) }
    var showVariants by remember { mutableStateOf(false) }
    var variant by rememberSaveable { mutableStateOf(Variant.STANDARD) }
    var timelineLimit by rememberSaveable { mutableStateOf<Int?>(GameSession.DEFAULT_TIMELINE_LIMIT) }
    var showLimits by remember { mutableStateOf(false) }
    var showOpponents by remember { mutableStateOf(false) }
    // Play the AI, if one is set up and was chosen.
    var preferAi by rememberSaveable { mutableStateOf(true) }
    val againstAi = preferAi && aiName != null
    var showAppearance by remember { mutableStateOf(false) }
    var showInvite by remember { mutableStateOf(false) }
    var showJoin by remember { mutableStateOf(false) }
    var modes by rememberSaveable(stateSaver = ModesSaver) { mutableStateOf(emptySet<Mode>()) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDiscardOnline by remember { mutableStateOf(false) }
    var titleSpot by remember { mutableStateOf<Offset?>(null) }
    var cardSpot by remember { mutableStateOf<Rect?>(null) }
    var explained by rememberSaveable { mutableStateOf<Mode?>(null) }

    BackHandler(enabled = page != MenuPage.HOME) { page = MenuPage.HOME }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // The game as it's being set up. The first page is always calm.
        val chosen = if (page == MenuPage.HOME) GameMode() else GameMode(modes = modes)
        // On a wide screen held sideways the title stands on the left and the card on the right,
        // so every page of the card fits without scrolling; otherwise one above the other.
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val twoPane = maxWidth >= 840.dp && maxWidth > maxHeight
        val screen = with(LocalDensity.current) { Offset(maxWidth.toPx(), maxHeight.toPx()) }
        Wallpaper(
            title = { titleSpot },
            modes = chosen.modes,
            modifier = Modifier.fillMaxSize(),
            // Below the title, down to the card or beside it.
            room = {
                val title = titleSpot
                val card = cardSpot
                if (title == null || card == null) null else if (twoPane) Rect(0f, title.y, card.left, screen.y) else Rect(0f, title.y, screen.x, card.top)
            },
        )
        val title: @Composable () -> Unit = {
            Column(
                Modifier.onGloballyPositioned { titleSpot = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height.toFloat()) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GameTitle(chosen.madness)
                Spacer(Modifier.height(12.dp))
                Text(
                    tagline(chosen.madness),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.inkSoft,
                    textAlign = TextAlign.Center,
                )
            }
        }
        val card: @Composable () -> Unit = {
            PlainCard(
                Modifier
                    .widthIn(max = 440.dp)
                    .fillMaxWidth()
                    .onGloballyPositioned { cardSpot = Rect(it.positionInRoot(), it.size.toSize()) },
            ) {
                // Pages slide in from the right going in, and back out to the right going home.
                val reducedMotion = LocalReducedMotion.current
                AnimatedContent(
                    page,
                    transitionSpec = {
                        if (reducedMotion) {
                            fadeIn(androidx.compose.animation.core.snap()) togetherWith fadeOut(androidx.compose.animation.core.snap())
                        } else {
                            val direction = if (targetState != MenuPage.HOME) 1 else -1
                            (slideInHorizontally { it / 4 * direction } + fadeIn())
                                .togetherWith(slideOutHorizontally { -it / 4 * direction } + fadeOut())
                                .using(SizeTransform(clip = false))
                        }
                    },
                    label = "menu page",
                ) { shown ->
                    Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        @Composable
                        fun settings(vararg more: Setting) = SettingTiles(
                            listOf(
                                Setting("Variant", variant.displayName) { showVariants = true },
                                Setting("Timelines", limitLabel(timelineLimit)) { showLimits = true },
                                *more,
                            ),
                        )

                        @Composable
                        fun modeToggles() {
                            ModeTiles(modes) { mode ->
                                modes = if (mode in modes) modes - mode else modes + mode
                                explained = mode
                            }
                            // As high for any of them, so nothing jumps. Read out as it changes, like it's seen.
                            Text(
                                explained?.summary ?: forDevice("Chess with time travel and parallel worlds. Tap a mode to add it."),
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.inkSoft,
                                minLines = 3,
                                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                            )
                            MadnessLine(GameMode(modes = modes), Modifier.padding(vertical = 6.dp))
                        }

                        when (shown) {
                            MenuPage.HOME -> {
                                if (resumable != null) {
                                    ResumeRow("Continue game", resumeSummary(resumable), "Discard this game", onContinue) { confirmDiscard = true }
                                }
                                if (canPlayOnline && resumableOnline != null) {
                                    ResumeRow(
                                        "Continue game with a friend",
                                        listOfNotNull(
                                            resumableOnline.opponentName?.let { "vs $it" },
                                            "you play ${resumableOnline.side.displayName}",
                                            resumableOnline.displayCode,
                                        ).joinToString(" · "),
                                        "Forget this online game",
                                        onContinueOnline,
                                    ) { confirmDiscardOnline = true }
                                }
                                if (resumable != null || (canPlayOnline && resumableOnline != null)) {
                                    HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Palette.cardEdge)
                                }
                                val nothingToContinue = resumable == null && !(canPlayOnline && resumableOnline != null)
                                val guided = firstSteps && nothingToContinue
                                if (guided) {
                                    // Standard chess against the computer, as White: nothing to choose first.
                                    MenuChoice("Play your first game", "New to this? The game shows you each step.", primary = true) {
                                        onStart(GameMode(computerSide = Side.BLACK, timelineLimit = GameSession.DEFAULT_TIMELINE_LIMIT))
                                    }
                                }
                                MenuChoice("Singleplayer", "Against the computer or an AI.", primary = nothingToContinue && !guided) { page = MenuPage.SINGLE }
                                MenuChoice(
                                    "Multiplayer",
                                    if (canPlayOnline) "Pass and play on this device, or a friend online." else "Pass and play on this device.",
                                ) { page = MenuPage.MULTI }
                                HorizontalDivider(Modifier.padding(vertical = 6.dp), color = Palette.cardEdge)
                                SecondaryButton(onClick = onPuzzles, modifier = Modifier.fillMaxWidth()) {
                                    Text("Puzzles")
                                    Spacer(Modifier.weight(1f))
                                    Text(puzzleProgress, style = MaterialTheme.typography.labelLarge.copy(fontFeatureSettings = TABULAR_NUMS), color = Palette.inkSoft)
                                }
                                FlowRow(Modifier.align(Alignment.CenterHorizontally), horizontalArrangement = Arrangement.Center) {
                                    TextButton(onClick = { showRules = true }) { Text("How to play") }
                                    TextButton(onClick = onAiSettings) { Text("AI opponent") }
                                    TextButton(onClick = { showAppearance = true }) { Text("Appearance") }
                                }
                            }
                            MenuPage.SINGLE -> {
                                PageHeader("Singleplayer") { page = MenuPage.HOME }
                                settings(Setting("Opponent", if (againstAi) aiName.orEmpty() else "Computer") { showOpponents = true })
                                modeToggles()
                                fun startAgainst(computerSide: Side) = onStart(
                                    GameMode(
                                        computerSide = computerSide,
                                        variant = variant,
                                        timelineLimit = timelineLimit,
                                        aiOpponent = againstAi,
                                        modes = modes,
                                    ),
                                )
                                // One call to action; the other side is the quieter choice.
                                SideBySide(
                                    { PrimaryButton(onClick = { startAgainst(Side.BLACK) }, modifier = it) { Text("Play as White") } },
                                    { SecondaryButton(onClick = { startAgainst(Side.WHITE) }, modifier = it) { Text("Play as Black") } },
                                )
                            }
                            MenuPage.MULTI -> {
                                PageHeader("Multiplayer") { page = MenuPage.HOME }
                                settings()
                                modeToggles()
                                PrimaryButton(
                                    onClick = { onStart(GameMode(variant = variant, timelineLimit = timelineLimit, modes = modes)) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Pass and play") }
                                if (canPlayOnline) {
                                    // One per row: side by side, the labels don't fit on narrow phones.
                                    SecondaryButton(onClick = { showInvite = true }, modifier = Modifier.fillMaxWidth()) { Text("Invite a friend") }
                                    SecondaryButton(onClick = { showJoin = true }, modifier = Modifier.fillMaxWidth()) { Text("Join a friend") }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (twoPane) {
            Row(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .padding(horizontal = 32.dp),
                horizontalArrangement = Arrangement.spacedBy(64.dp, Alignment.CenterHorizontally),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(Modifier.weight(1f, fill = false).align(Alignment.Top).padding(top = 48.dp)) { title() }
                // Centred in the height, and scrolling only if a page is ever taller than the screen.
                BoxWithConstraints(Modifier.width(440.dp).fillMaxHeight()) {
                    val height = maxHeight
                    Column(
                        Modifier
                            .verticalScroll(rememberScrollState())
                            .heightIn(min = height)
                            .padding(vertical = 24.dp),
                        verticalArrangement = Arrangement.Center,
                    ) { card() }
                }
            }
        } else {
            // The title at the top, the card at the bottom by the thumb, and the board between them.
            Column(
                Modifier
                    .fillMaxSize()
                    .safeDrawingPadding()
                    .verticalScroll(rememberScrollState())
                    .heightIn(min = maxHeight - insets.calculateTopPadding() - insets.calculateBottomPadding())
                    .padding(start = 16.dp, end = 16.dp, top = 40.dp, bottom = 16.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                title()
                Spacer(Modifier.height(96.dp))
                card()
            }
        }
    }

    if (showRules) RulesDialog(onDismiss = { showRules = false })
    if (confirmDiscard) {
        AlertDialog(
            modifier = MenuDialogWidth,
            onDismissRequest = { confirmDiscard = false },
            confirmButton = {
                DestructiveTextButton("Discard") {
                    confirmDiscard = false
                    onDiscard()
                }
            },
            dismissButton = { TextButton(onClick = { confirmDiscard = false }) { Text("Keep it") } },
            title = { Text("Discard this game?") },
            text = { Text("It can't be continued afterwards.") },
        )
    }
    if (confirmDiscardOnline && resumableOnline != null) {
        ForgetOnlineDialog(
            resumableOnline,
            replaced = false,
            onForget = {
                confirmDiscardOnline = false
                onDiscardOnline()
            },
            onKeep = { confirmDiscardOnline = false },
        )
    }
    if (showAppearance) {
        // Stays open on a choice, so the two can be compared behind it.
        AppearanceDialog(selected = appearance, onSelect = onAppearance, onDismiss = { showAppearance = false })
    }
    if (showOpponents) {
        OpponentDialog(
            aiName = aiName,
            againstAi = againstAi,
            onChoose = { ai ->
                preferAi = ai
                showOpponents = false
            },
            onSetUp = {
                showOpponents = false
                onAiSettings()
            },
            onDismiss = { showOpponents = false },
        )
    }
    if (showInvite) {
        InviteDialog(
            variant = variant,
            timelineLimit = timelineLimit,
            modes = modes,
            playerName = playerName,
            resumableOnline = resumableOnline,
            onInvite = { side, name ->
                showInvite = false
                onInvite(variant, timelineLimit, side, name, modes)
            },
            onDismiss = { showInvite = false },
        )
    }
    if (showJoin) {
        JoinDialog(
            onJoin = { code ->
                showJoin = false
                onJoin(code)
            },
            onDismiss = { showJoin = false },
        )
    }
    if (showLimits) {
        LimitDialog(
            selected = timelineLimit,
            onSelect = {
                timelineLimit = it
                showLimits = false
            },
            onDismiss = { showLimits = false },
        )
    }
    if (showVariants) {
        VariantDialog(
            selected = variant,
            onSelect = {
                variant = it
                showVariants = false
            },
            onDismiss = { showVariants = false },
        )
    }
}

/**
 * The menu's dialogs are no wider than its card: on a tablet they'd otherwise stretch to 560 dp,
 * with lines too long to read comfortably. Phones are narrower than this anyway.
 */
internal val MenuDialogWidth = Modifier.widthIn(max = 440.dp)

/** A game on offer to continue, with a button to throw it away. */
@Composable
private fun ResumeRow(title: String, summary: String, discardLabel: String, onContinue: () -> Unit, onDiscard: () -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        PrimaryButton(onClick = onContinue, modifier = Modifier.weight(1f)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    summary,
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.onAccent.copy(alpha = 0.75f),
                    textAlign = TextAlign.Center,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        ToolButton(Icons.Filled.Close, discardLabel, onDiscard)
    }
}

/** A way into one of the menu's pages: its name, what's in it, and an arrow. */
@Composable
private fun MenuChoice(title: String, description: String, primary: Boolean = false, onClick: () -> Unit) {
    val content: @Composable RowScope.() -> Unit = {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(
                description,
                style = MaterialTheme.typography.bodySmall,
                color = if (primary) Palette.onAccent.copy(alpha = 0.72f) else Palette.inkSoft,
            )
        }
        Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = if (primary) Palette.onAccent else Palette.accent)
    }
    if (primary) {
        PrimaryButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), content = content)
    } else {
        SecondaryButton(onClick = onClick, modifier = Modifier.fillMaxWidth(), content = content)
    }
}

/** A page's title, with the way back to the menu's first page. */
@Composable
private fun PageHeader(title: String, onBack: () -> Unit) {
    // With a keyboard, focus lands here when the page opens, rather than being lost with the
    // button that opened it. Otherwise nothing changes: it would show the tooltip.
    val back = remember { FocusRequester() }
    val input = LocalInputModeManager.current
    LaunchedEffect(Unit) { if (input.inputMode == InputMode.Keyboard) runCatching { back.requestFocus() } }
    Row(verticalAlignment = Alignment.CenterVertically) {
        ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack, modifier = Modifier.focusRequester(back))
        Spacer(Modifier.width(12.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
    }
}

/** A setting with a value to choose: its [title] over its [value]. */
private class Setting(val title: String, val value: String, val onClick: () -> Unit)

/** The game's settings side by side; with large text, one below the other. */
@Composable
private fun SettingTiles(settings: List<Setting>) = SideBySide(*settings.map<Setting, @Composable (Modifier) -> Unit> { { modifier -> SettingTile(it, modifier) } }.toTypedArray())

/** [parts] in a row, as wide and as high as each other; with large text, one below the other. */
@Composable
private fun SideBySide(vararg parts: @Composable (Modifier) -> Unit) {
    if (LocalDensity.current.fontScale > 1.3f) {
        for (part in parts) part(Modifier.fillMaxWidth())
    } else {
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (part in parts) part(Modifier.weight(1f).fillMaxHeight())
        }
    }
}

@Composable
private fun SettingTile(setting: Setting, modifier: Modifier) {
    Surface(
        onClick = setting.onClick,
        modifier = modifier.semantics { role = Role.Button },
        shape = MaterialTheme.shapes.medium,
        color = Palette.background,
        border = BorderStroke(1.dp, Palette.presentEdge),
    ) {
        Column(Modifier.heightIn(min = 48.dp).padding(horizontal = 8.dp, vertical = 8.dp)) {
            Text(setting.title, style = MaterialTheme.typography.labelMedium, color = Palette.inkSoft)
            Text(setting.value, style = MaterialTheme.typography.titleSmall.copy(fontSize = 14.sp), maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** The modes to switch on and off, two in a row. */
@Composable
private fun ModeTiles(modes: Set<Mode>, onToggle: (Mode) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (pair in Mode.entries.chunked(2)) {
            val tiles = pair.map<Mode, @Composable (Modifier) -> Unit> { mode -> { modifier -> ModeTile(mode, mode in modes, { onToggle(mode) }, modifier) } }
            // One left over is no wider than the others.
            SideBySide(*tiles.toTypedArray(), *Array(2 - pair.size) { { modifier -> Spacer(modifier) } })
        }
    }
}

/** A mode that's on or off, with a tick box in its own colour: all of it is one switch. */
@Composable
private fun ModeTile(mode: Mode, on: Boolean, onToggle: () -> Unit, modifier: Modifier) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.showsFocusAsState()
    val shape = MaterialTheme.shapes.medium
    Row(
        modifier
            .heightIn(min = 48.dp)
            .clip(shape)
            .background(if (on) mode.colour.copy(alpha = 0.2f) else Color.Transparent)
            .border(if (focused) 3.dp else 1.dp, if (focused) Palette.selection.copy(alpha = 1f) else if (on) mode.colour else Palette.presentEdge, shape)
            .toggleable(on, interaction, LocalIndication.current, role = Role.Switch, onValueChange = { onToggle() })
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        val box = RoundedCornerShape(2.dp)
        Box(Modifier.size(20.dp).then(if (on) Modifier.background(mode.colour, box) else Modifier.border(1.5.dp, Palette.controlEdge, box)), contentAlignment = Alignment.Center) {
            if (on) Icon(Icons.Filled.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(16.dp))
        }
        Text(mode.label, style = MaterialTheme.typography.titleSmall)
    }
}

@Composable
private fun InviteDialog(
    variant: Variant,
    timelineLimit: Int?,
    modes: Set<Mode>,
    playerName: String,
    /** Another online game, which the new one replaces. */
    resumableOnline: Ticket?,
    onInvite: (Side, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(playerName) }
    val valid = Ticket.parseName(name)
    // The side chosen, until the player has agreed to forget the other game.
    var chosen by remember { mutableStateOf<Side?>(null) }
    val invite = { side: Side -> if (resumableOnline != null) chosen = side else valid?.let { onInvite(side, it) } }
    val side = chosen
    if (side != null && resumableOnline != null) {
        ForgetOnlineDialog(resumableOnline, replaced = true, onForget = { valid?.let { onInvite(side, it) } }, onKeep = { chosen = null })
        return
    }
    val rules = namesInSentence(modes)
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Invite a friend") },
        text = {
            // Scrolls, so the choice of side stays in reach with the keyboard up or in landscape.
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "You'll get a link to send to your friend, to play on their own phone, tablet or PC. " +
                        "${variant.displayName}, ${limitLabel(timelineLimit).lowercase()}${if (rules.isEmpty()) "" else ", with $rules"}, as chosen under Multiplayer." +
                        if (Mode.POSSESSION in modes) " For Possession, your friend needs the latest version of the app." else "",
                    style = MaterialTheme.typography.bodyMedium,
                )
                NameField(name, onChange = { name = it })
                PrimaryButton(onClick = { invite(Side.WHITE) }, enabled = valid != null, modifier = Modifier.fillMaxWidth()) {
                    Text("I play White")
                }
                SecondaryButton(onClick = { invite(Side.BLACK) }, enabled = valid != null, modifier = Modifier.fillMaxWidth()) {
                    Text("I play Black")
                }
            }
        },
    )
}

@Composable
private fun JoinDialog(onJoin: (String) -> Unit, onDismiss: () -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val code = Ticket.parseCode(text)
    // Ready to type into, which matters with a keyboard; on a touch screen it brings up the keyboard.
    val field = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { field.requestFocus() } }
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = { code?.let(onJoin) }, enabled = code != null) { Text("Join") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Join a friend") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Type the code from your friend's invitation, or paste the link.", style = MaterialTheme.typography.bodyMedium)
                OutlinedTextField(
                    value = text,
                    onValueChange = { text = it },
                    singleLine = true,
                    placeholder = { Text("ABCDE-FGHJK") },
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Ascii,
                        capitalization = KeyboardCapitalization.Characters,
                        autoCorrectEnabled = false,
                        imeAction = ImeAction.Done,
                    ),
                    keyboardActions = KeyboardActions(onDone = { code?.let(onJoin) }),
                    modifier = Modifier.fillMaxWidth().focusRequester(field),
                )
            }
        },
    )
}

/** Playing the built-in computer, or the language model set up in AI settings ([aiName], if any). */
@Composable
private fun OpponentDialog(aiName: String?, againstAi: Boolean, onChoose: (Boolean) -> Unit, onSetUp: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Opponent") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                val options = listOfNotNull(
                    Triple(false, "Computer", "The built-in engine: looks two turns ahead, plays solidly."),
                    aiName?.let { Triple(true, it, "A language model, set up in AI opponent. Chooses among the engine's legal turns, and talks.") },
                )
                for ((ai, label, detail) in options) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(ai == againstAi, role = Role.RadioButton, onClick = { onChoose(ai) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = ai == againstAi, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(label, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(detail, style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
                        }
                    }
                }
                TextButton(onClick = onSetUp) { Text(if (aiName == null) "Set up an AI opponent…" else "AI opponent settings…") }
            }
        },
    )
}

/** E.g. "vs computer · Standard · turn 12 · 3 timelines". */
private fun resumeSummary(game: GameSession): String {
    val parts = mutableListOf(
        when (game.mode.kind) {
            GameKind.AI -> "vs AI"
            GameKind.COMPUTER -> "vs computer"
            GameKind.ONLINE -> "Online"
            GameKind.PUZZLE -> "Puzzle"
            GameKind.PASS_AND_PLAY -> "Pass and play"
        },
    )
    parts += game.mode.variant.displayName
    parts += Mode.entries.filter { it in game.mode.modes }.map { it.label }
    parts += "turn ${Notation.turnNumber(game.state.present)}"
    if (game.state.timelines.size > 1) parts += "${game.state.timelines.size} timelines"
    return parts.joinToString(" · ")
}

/** Keeps the modes chosen in the menu by their names. */
private val ModesSaver = listSaver<Set<Mode>, String>(save = { modes -> modes.map { it.name } }, restore = { names -> names.map(Mode::valueOf).toSet() })

private val LIMITS: List<Int?> = (1..8).toList() + null

private fun limitLabel(limit: Int?) = if (limit == null) "Unlimited" else "Up to $limit each"

@Composable
private fun LimitDialog(selected: Int?, onSelect: (Int?) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Timelines") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    "Once a player has created this many timelines, they can't branch any more. A " +
                        "limit keeps the multiverse small enough for the game to reliably tell whether " +
                        "a position is checkmate.",
                    style = MaterialTheme.typography.bodySmall,
                    color = Palette.inkSoft,
                )
                Spacer(Modifier.height(8.dp))
                for (option in LIMITS) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(option == selected, role = Role.RadioButton, onClick = { onSelect(option) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(limitLabel(option), style = MaterialTheme.typography.titleSmall)
                            Text(
                                when {
                                    option == null -> "Branch as often as you like. In huge games the game may not recognise checkmate."
                                    option == GameSession.DEFAULT_TIMELINE_LIMIT -> "Recommended. Checkmate is reliably recognised."
                                    option < GameSession.DEFAULT_TIMELINE_LIMIT -> "Smaller, quicker games."
                                    else -> "Bigger games; checkmate is nearly always recognised."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = Palette.inkSoft,
                            )
                        }
                    }
                }
            }
        },
    )
}

/** Light or dark, or as the device is. */
@Composable
private fun AppearanceDialog(selected: Appearance, onSelect: (Appearance) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Done") } },
        title = { Text("Appearance") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (option in Appearance.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(option == selected, role = Role.RadioButton, onClick = { onSelect(option) }),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Text(option.displayName, style = MaterialTheme.typography.titleSmall, modifier = Modifier.padding(start = 12.dp))
                    }
                }
            }
        },
    )
}

@Composable
private fun VariantDialog(selected: Variant, onSelect: (Variant) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
        title = { Text("Variant") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                for (option in Variant.entries) {
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .selectable(option == selected, role = Role.RadioButton, onClick = { onSelect(option) })
                            .padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = option == selected, onClick = null)
                        Column(Modifier.padding(start = 12.dp)) {
                            Text(option.displayName, style = MaterialTheme.typography.titleSmall)
                            Text(option.description, style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
                        }
                    }
                }
            }
        },
    )
}
