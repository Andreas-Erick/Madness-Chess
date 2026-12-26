package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andreaserick.multiversechess.online.Connecting
import com.andreaserick.multiversechess.online.Invitation
import com.andreaserick.multiversechess.online.OnlineStatus
import com.andreaserick.multiversechess.online.Ticket
import kotlinx.coroutines.delay

/** The host's wait for a friend: the invitation to send, until the friend opens it. */
@Composable
fun LobbyScreen(status: OnlineStatus, onBack: () -> Unit, modifier: Modifier = Modifier) {
    val share = rememberShare()
    val copy = rememberCopy()
    val haptics = LocalHapticFeedback.current
    var copied by remember { mutableStateOf(false) }
    LaunchedEffect(copied) {
        if (copied) {
            delay(1_500)
            copied = false
        }
    }
    OnlinePage(onBack, modifier) {
        Text("Invite a friend", style = MaterialTheme.typography.titleLarge)
        Text(
            "Send this link only to the friend you want to play: whoever opens it first takes " +
                "the seat. When they open it, the game begins. If it opens in a browser, they can " +
                "choose Join a friend in the app and type the code.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.inkSoft,
        )
        // Selectable, so the code or link can be copied with a mouse into another app beside this one.
        SelectionContainer {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            status.ticket.displayCode,
            style = MaterialTheme.typography.headlineMedium,
            fontFamily = FontFamily.Monospace,
            fontWeight = FontWeight.SemiBold,
            letterSpacing = 3.sp,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp),
        )
        Text(status.link, style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center)
        }
        }
        if (share != null) {
            PrimaryButton(onClick = { share("Invite a friend", "Play Madness Chess with me: ${status.link}") }, modifier = Modifier.fillMaxWidth()) { Text("Share link") }
        }
        val copyLink = {
            if (copy(status.link)) {
                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                copied = true
            }
        }
        // Announced when it changes to "Copied", for those who can't see it.
        val announced = Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }
        val label: @Composable () -> Unit = { Text(if (copied) "Copied \u2713" else "Copy link") }
        if (share != null) SecondaryButton(copyLink, announced) { label() } else PrimaryButton(copyLink, announced) { label() }
        Text(ticketSummary(status.ticket), style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
        when {
            status.problem != null -> Text(status.problem, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            else -> Waiting(if (status.connected) "Waiting for your friend…" else "Connecting…")
        }
    }
}

/** An invitation opened: who invites this player, to what, and their name to join with. */
@Composable
fun InvitationScreen(
    invitation: Invitation,
    playerName: String,
    /** Another online game, which joining this one replaces. */
    resumableOnline: Ticket?,
    onJoin: (String) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var name by rememberSaveable { mutableStateOf(playerName) }
    val valid = Ticket.parseName(name)
    var confirmForget by remember { mutableStateOf(false) }
    val join = { if (resumableOnline != null) confirmForget = true else valid?.let(onJoin) }
    if (confirmForget && resumableOnline != null) {
        ForgetOnlineDialog(
            resumableOnline,
            replaced = true,
            onForget = {
                confirmForget = false
                valid?.let(onJoin)
            },
            onKeep = { confirmForget = false },
        )
    }
    OnlinePage(onBack, modifier) {
        Text("${invitation.hostName} invites you to play", style = MaterialTheme.typography.titleLarge)
        val limit = invitation.timelineLimit?.let { "up to $it timelines each" } ?: "unlimited timelines"
        Text(
            "You play ${invitation.hostSide.opponent.displayName} · ${invitation.variant.displayName} · $limit" + ruleNames(invitation.modes),
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.inkSoft,
        )
        NameField(name, onChange = { name = it }, onDone = { if (valid != null) join() })
        PrimaryButton(onClick = { join() }, enabled = valid != null, modifier = Modifier.fillMaxWidth()) { Text("Join the game") }
    }
}

/** Asks before the online game [game] is forgotten: thrown away from the menu, or [replaced] by another one. */
@Composable
internal fun ForgetOnlineDialog(game: Ticket, replaced: Boolean, onForget: () -> Unit, onKeep: () -> Unit) {
    AlertDialog(
        modifier = MenuDialogWidth,
        onDismissRequest = onKeep,
        confirmButton = { DestructiveTextButton("Forget it", onForget) },
        dismissButton = { TextButton(onClick = onKeep) { Text("Keep it") } },
        title = { Text(if (replaced) "Forget your other online game?" else "Forget this online game?") },
        text = { Text(forgetOnlineText(game.opponentName, replaced)) },
    )
}

/** What forgetting an online game means, with [friend] if they've joined it. */
internal fun forgetOnlineText(friend: String?, replaced: Boolean): String {
    val why = if (replaced) "Only one online game is kept at a time. " else ""
    return why + if (friend == null) {
        "Nobody has joined it yet. You won't be able to come back to it, so don't send its link."
    } else {
        "You won't be able to come back to it, and $friend won't be told. To end it properly, " +
            "continue ${if (replaced) "it from the menu" else "the game"} and resign from ⋮ instead."
    }
}

/** The name a player gives for an online game, shown to the other player. */
@Composable
fun NameField(name: String, onChange: (String) -> Unit, onDone: (() -> Unit)? = null) {
    val focusManager = LocalFocusManager.current
    OutlinedTextField(
        value = name,
        // Longer names are cut off as they're typed, rather than refused later.
        onValueChange = { text -> if (text.codePointCount(0, text.length) <= Ticket.MAX_NAME_LENGTH) onChange(text) },
        label = { Text("Your name") },
        supportingText = {
            Row {
                Text("Shown to your friend in this game", Modifier.weight(1f))
                Text(
                    "${name.codePointCount(0, name.length)}/${Ticket.MAX_NAME_LENGTH}",
                    style = LocalTextStyle.current.copy(fontFeatureSettings = TABULAR_NUMS),
                )
            }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
        keyboardActions = KeyboardActions(onDone = {
            focusManager.clearFocus()
            onDone?.invoke()
        }),
        modifier = Modifier.fillMaxWidth(),
    )
}

/** Creating or joining a game: a spinner, or what went wrong. */
@Composable
fun ConnectingScreen(connecting: Connecting, onRetry: () -> Unit, onBack: () -> Unit, modifier: Modifier = Modifier) {
    OnlinePage(onBack, modifier) {
        Text("Play a friend", style = MaterialTheme.typography.titleLarge)
        if (connecting.error == null) {
            Waiting(connecting.title)
        } else {
            Text(connecting.error, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(onClick = onBack, modifier = Modifier.weight(1f)) { Text("Back") }
                PrimaryButton(onClick = onRetry, modifier = Modifier.weight(1f)) { Text("Try again") }
            }
        }
    }
}

/** E.g. "You play White · Standard · up to 4 timelines each". */
fun ticketSummary(ticket: Ticket): String {
    val limit = ticket.timelineLimit?.let { "up to $it timelines each" } ?: "unlimited timelines"
    return "You play ${ticket.side.displayName} · ${ticket.variant.displayName} · $limit" + ruleNames(ticket.modes)
}

@Composable
private fun Waiting(text: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Spiral(size = 16.dp)
        Spacer(Modifier.width(10.dp))
        Text(text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun OnlinePage(onBack: () -> Unit, modifier: Modifier, content: @Composable () -> Unit) {
    Box(modifier.fillMaxSize().background(Palette.background)) {
        Column(
            Modifier
                .fillMaxSize()
                .safeDrawingPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Lined up with the card below, which on a tablet sits in the middle rather than at the edge.
            Box(Modifier.widthIn(max = 440.dp).fillMaxWidth()) { ToolButton(Icons.AutoMirrored.Filled.ArrowBack, "Back", onBack) }
            Spacer(Modifier.height(32.dp))
            PlainCard(Modifier.widthIn(max = 440.dp).fillMaxWidth()) {
                Column(Modifier.fillMaxWidth().padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) { content() }
            }
        }
    }
}
