package com.andreaserick.multiversechess.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.SizeTransform
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.InputMode
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalInputModeManager
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.GameKind
import com.andreaserick.multiversechess.engine.GameSession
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
    onInvite: (Variant, Int?, Side, String, inferno: Boolean, quantum: Boolean) -> Unit,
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
    var inferno by rememberSaveable { mutableStateOf(false) }
    var quantum by rememberSaveable { mutableStateOf(false) }
    var confirmDiscard by remember { mutableStateOf(false) }
    var confirmDiscardOnline by remember { mutableStateOf(false) }
    var titleSpot by remember { mutableStateOf<Offset?>(null) }

    BackHandler(enabled = page != MenuPage.HOME) { page = MenuPage.HOME }

    BoxWithConstraints(modifier.fillMaxSize()) {
        // The game as it's being set up. The first page is always calm.
        val chosen = if (page == MenuPage.HOME) GameMode() else GameMode(inferno = inferno, quantum = quantum)
        Wallpaper(title = { titleSpot }, inferno = chosen.inferno, quantum = chosen.quantum, modifier = Modifier.fillMaxSize())
        // On a wide screen held sideways the title stands on the left and the card on the right,
        // so every page of the card fits without scrolling; otherwise one above the other.
        val insets = WindowInsets.safeDrawing.asPaddingValues()
        val twoPane = maxWidth >= 840.dp && maxWidth > maxHeight
        val title: @Composable () -> Unit = {
            Column(
                Modifier.onGloballyPositioned { titleSpot = it.positionInRoot() + Offset(it.size.width / 2f, it.size.height.toFloat()) },
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                GameTitle(chosen.madness)
                Spacer(Modifier.height(12.dp))
                Text(
                    "Time travel, parallel worlds,\nand a queen who's losing it.",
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
                    .fillMaxWidth(),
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
                        fun modes() {
                            ToggleRow(
                                "Inferno",
                                "Taken pieces go to the Inferno. Solve puzzles there, while the game goes on, to win them back.",
                                Palette.inferno,
                                checked = inferno,
                                onCheckedChange = { inferno = it },
                            )
                            ToggleRow(
                                "Quantum",
                                "A piece can split and stand in two places at once. Attack one and chance decides which was real.",
                                Palette.quantum,
                                checked = quantum,
                                onCheckedChange = { quantum = it },
                            )
                            MadnessLine(GameMode(inferno = inferno, quantum = quantum), Modifier.padding(vertical = 6.dp))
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
                                modes()
                                fun startAgainst(computerSide: Side) = onStart(
                                    GameMode(
                                        computerSide = computerSide,
                                        variant = variant,
                                        timelineLimit = timelineLimit,
                                        aiOpponent = againstAi,
                                        inferno = inferno,
                                        quantum = quantum,
                                    ),
                                )
                                PrimaryButton(
                                    onClick = { startAgainst(Side.BLACK) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Play as White") }
                                // One call to action; the other side is the quieter choice.
                                SecondaryButton(
                                    onClick = { startAgainst(Side.WHITE) },
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Play as Black") }
                            }
                            MenuPage.MULTI -> {
                                PageHeader("Multiplayer") { page = MenuPage.HOME }
                                settings()
                                modes()
                                PrimaryButton(
                                    onClick = { onStart(GameMode(variant = variant, timelineLimit = timelineLimit, inferno = inferno, quantum = quantum)) },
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
        val friend = resumableOnline.opponentName
        AlertDialog(
            modifier = MenuDialogWidth,
            onDismissRequest = { confirmDiscardOnline = false },
            confirmButton = {
                DestructiveTextButton("Forget it") {
                    confirmDiscardOnline = false
                    onDiscardOnline()
                }
            },
            dismissButton = { TextButton(onClick = { confirmDiscardOnline = false }) { Text("Keep it") } },
            title = { Text("Forget this online game?") },
            text = {
                Text(
                    if (friend == null) {
                        "Nobody has joined it yet. You won't be able to come back to it, so don't send its link."
                    } else {
                        "You won't be able to come back to it, and $friend won't be told. To end it properly, " +
                            "continue the game and resign from ⋮ instead."
                    },
                )
            },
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
            inferno = inferno,
            quantum = quantum,
            playerName = playerName,
            onInvite = { side, name ->
                showInvite = false
                onInvite(variant, timelineLimit, side, name, inferno, quantum)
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
private val MenuDialogWidth = Modifier.widthIn(max = 440.dp)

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
private fun SettingTiles(settings: List<Setting>) {
    if (LocalDensity.current.fontScale > 1.3f) {
        for (setting in settings) SettingTile(setting, Modifier.fillMaxWidth())
    } else {
        Row(Modifier.height(IntrinsicSize.Max), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            for (setting in settings) SettingTile(setting, Modifier.weight(1f).fillMaxHeight())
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

/** A mode that's on or off, in its own [color]: the whole row is one switch, named by its title for screen readers. */
@Composable
private fun ToggleRow(title: String, description: String, color: Color, checked: Boolean, onCheckedChange: (Boolean) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(description, style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
        }
        Spacer(Modifier.width(12.dp))
        Switch(checked = checked, onCheckedChange = null, colors = SwitchDefaults.colors(checkedTrackColor = color, checkedThumbColor = Color.White))
    }
}

@Composable
private fun InviteDialog(
    variant: Variant,
    timelineLimit: Int?,
    inferno: Boolean,
    quantum: Boolean,
    playerName: String,
    onInvite: (Side, String) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by rememberSaveable { mutableStateOf(playerName) }
    val valid = Ticket.parseName(name)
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
                        "${variant.displayName}, ${limitLabel(timelineLimit).lowercase()}${listOfNotNull("the Inferno".takeIf { inferno }, "Quantum".takeIf { quantum }).takeIf { it.isNotEmpty() }?.joinToString(" and ", prefix = ", with ").orEmpty()}, as chosen under Multiplayer.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                NameField(name, onChange = { name = it })
                PrimaryButton(onClick = { valid?.let { onInvite(Side.WHITE, it) } }, enabled = valid != null, modifier = Modifier.fillMaxWidth()) {
                    Text("I play White")
                }
                SecondaryButton(onClick = { valid?.let { onInvite(Side.BLACK, it) } }, enabled = valid != null, modifier = Modifier.fillMaxWidth()) {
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
    if (game.mode.inferno) parts += "Inferno"
    if (game.mode.quantum) parts += "Quantum"
    parts += "turn ${Notation.turnNumber(game.state.present)}"
    if (game.state.timelines.size > 1) parts += "${game.state.timelines.size} timelines"
    return parts.joinToString(" · ")
}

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
