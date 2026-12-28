package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.andreaserick.multiversechess.engine.GameKind
import com.andreaserick.multiversechess.engine.GameSession
import com.andreaserick.multiversechess.engine.Side

/** Whether the board has to stay covered until the player to move has taken the device: with Amnesia, when two share it. */
internal fun changesHands(session: GameSession, ready: Side?): Boolean =
    session.mode.kind == GameKind.PASS_AND_PLAY && session.sight != null && ready != session.state.sideToMove

/** In place of the board while the device is passed on to the player of [side]. */
@Composable
fun HandOverScreen(side: Side, onReady: () -> Unit, onExit: () -> Unit, modifier: Modifier = Modifier) {
    Box(
        modifier.fillMaxSize().background(Palette.background).windowInsetsPadding(WindowInsets.safeDrawing).padding(20.dp),
        contentAlignment = Alignment.Center,
    ) {
        PlainCard(Modifier.widthIn(max = 420.dp).fillMaxWidth()) {
            Column(Modifier.verticalScroll(rememberScrollState()).padding(20.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    SideDisc(side)
                    Text("Pass the device to ${side.displayName}", style = MaterialTheme.typography.titleMedium)
                }
                Text("With Amnesia, each of you sees only what your own pieces can reach.", style = MaterialTheme.typography.bodyMedium, color = Palette.inkSoft)
                PrimaryButton(onClick = onReady, modifier = Modifier.fillMaxWidth()) { Text("I'm ${side.displayName}") }
                SecondaryButton(onClick = onExit, modifier = Modifier.fillMaxWidth()) { Text("Back to the menu") }
            }
        }
    }
}
