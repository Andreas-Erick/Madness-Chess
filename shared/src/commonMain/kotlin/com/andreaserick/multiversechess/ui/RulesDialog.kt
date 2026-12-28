package com.andreaserick.multiversechess.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import com.andreaserick.multiversechess.engine.GameMode
import com.andreaserick.multiversechess.engine.Mode

/** How to play, beginning with what's special about the [game] being played, if it's opened from one. */
@Composable
fun RulesDialog(onDismiss: () -> Unit, onShowTipsAgain: (() -> Unit)? = null, game: GameMode? = null) {
    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = { TextButton(onClick = onDismiss) { Text("Got it") } },
        title = { Text("How to play") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                if (game != null) ThisGame(game)
                for ((heading, body) in RULES) {
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(heading, style = MaterialTheme.typography.titleSmall, color = Palette.accent)
                        Text(forDevice(body), style = MaterialTheme.typography.bodyMedium)
                    }
                }
                Text("Reading the boards", style = MaterialTheme.typography.titleSmall, color = Palette.accent)
                BoardLegend()
                Text("Buttons", style = MaterialTheme.typography.titleSmall, color = Palette.accent)
                for (button in BUTTONS) ButtonHelpRow(button)
                onShowTipsAgain?.let { show ->
                    TextButton(onClick = {
                        show()
                        onDismiss()
                    }) { Text("Show beginner tips again") }
                }
            }
        },
    )
}

/** The madness, the variant and the modes of [game]. */
@Composable
private fun ThisGame(game: GameMode) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("This game", style = MaterialTheme.typography.titleSmall, color = Palette.accent)
        MadnessLine(game)
        Text("${game.variant.displayName}: ${game.variant.description}", style = MaterialTheme.typography.bodyMedium)
        for (mode in Mode.entries.filter { it in game.modes }) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Box(Modifier.padding(top = 3.dp).size(14.dp).background(mode.colour, RoundedCornerShape(1.dp)))
                Column {
                    Text(mode.label, style = MaterialTheme.typography.labelLarge)
                    Text(mode.summary, style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
                }
            }
        }
    }
}

/** One button explained in How to play: an [icon], or a labelled one reading [label]. */
private class ButtonHelp(val name: String, val text: String, val icon: ImageVector? = null, val label: String? = null)

private val BUTTONS = listOf(
    ButtonHelp(
        "Back",
        "Leave the game; it's saved, and Continue game in the menu picks it up again. The × beside Continue game throws it away.",
        icon = Icons.AutoMirrored.Filled.ArrowBack,
    ),
    ButtonHelp("How to play", "Opens these rules.", icon = Icons.Filled.Info),
    ButtonHelp(
        "More",
        "In a game: the move list, Stuck? Check for a legal turn (searches every turn when you think you're stuck) and " +
            "Resign. In a puzzle: a hint, restarting it, and showing the solution.",
        icon = Icons.Filled.MoreVert,
    ),
    ButtonHelp("Restart puzzle", "Puts the puzzle back to its start. Undo takes you back to where you were.", icon = Icons.Filled.Refresh),
    ButtonHelp("Overview", "Zooms out to show the whole multiverse.", icon = OverviewIcon),
    ButtonHelp("History view", "Shows only the selected piece's timeline through time, without your opponent's boards.", icon = HistoryIcon),
    ButtonHelp("Parallel view", "Shows only the selected piece's moment, across every timeline.", icon = ParallelIcon),
    ButtonHelp("Split", "With Quantum, splits the selected piece in two: tap a square for each half.", label = "Split"),
    ButtonHelp("Undo", "Takes back your last move. Against the computer, it also takes back its reply.", label = "Undo"),
    ButtonHelp("Present", "Brings you back to the boards you have to play.", label = "Present"),
    ButtonHelp("End turn", "Ends your turn once every board in the present has been played.", label = "End turn"),
)

@Composable
private fun ButtonHelpRow(button: ButtonHelp) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.width(72.dp), contentAlignment = Alignment.Center) {
            if (button.icon != null) {
                Box(
                    Modifier
                        .size(36.dp)
                        .background(Palette.card, RoundedCornerShape(4.dp))
                        .border(1.dp, Palette.presentEdge, RoundedCornerShape(4.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(button.icon, contentDescription = null, tint = Palette.ink, modifier = Modifier.size(20.dp))
                }
            } else {
                Text(
                    button.label.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier
                        .border(1.dp, Palette.ink.copy(alpha = 0.7f), RoundedCornerShape(4.dp))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(button.name, style = MaterialTheme.typography.labelLarge)
            Text(forDevice(button.text), style = MaterialTheme.typography.bodySmall, color = Palette.inkSoft)
        }
    }
}

private val RULES = listOf(
    "The short version" to
        "It's chess, but pieces can also move to earlier boards, and that starts a new timeline: a " +
        "new row of boards. Tap one of your pieces, tap a marked square, and once every board with " +
        "a chequered ring has a move, tap End turn. Checkmate a king on any board to win. " +
        (if (OnComputer) "Point at an icon button" else "Hold an icon button (or point at it with a mouse)") +
        " to see what it does. The rest below is for when you want it.",
    "The multiverse" to
        "Each row is a timeline (a wide band) and each column a half-move, advancing to the right. " +
        (if (OnComputer) "Drag to pan, and zoom with the mouse wheel. F11 fills the screen. " else "Drag to pan and pinch to zoom, or zoom with a mouse wheel. ") +
        "With a keyboard, Enter ends your " +
        "turn, Ctrl+Z takes back a move, P returns to the present, Esc puts a piece down, the " +
        "arrows pan and + and - zoom.",
    "Finding your way" to
        "Tap a timeline's ribbon, or its label on the left edge, to see the whole timeline. Tap a " +
        "board that's too small to play on to zoom in on it. The Overview button (four corners) shows the whole " +
        "multiverse, and Present brings you back to the boards you have to play. History view " +
        "keeps only the selected piece's timeline, through time; Parallel view only its moment, " +
        "across every timeline. Both hide your opponent's boards.",
    "Four dimensions" to
        "Pieces move as in chess, but through file, rank, time (one step = one full turn back) and " +
        "timeline (one row up or down).",
    "Pieces" to
        "Rook: any distance along one dimension. Bishop: equal distance along two. Queen: equal " +
        "distance along any number. King: one step in any combination. Knight: two along one " +
        "dimension and one along another.",
    "Pawns" to
        "Pawns advance one rank, or one timeline toward the opponent (up for White, down for Black); " +
        "an unmoved pawn may go two either way. They capture diagonally on the board, or one " +
        "timeline forward and one turn back or ahead.",
    "Branching" to
        "Moving to an earlier board creates a new timeline. Moving to the latest board of another " +
        "timeline just continues it.",
    "The present" to
        "The pale column marks the present: the earliest end of any active timeline. You must move " +
        "on every board in it (chequered ring), may move on your other raised boards, then tap End turn.",
    "Timeline limit" to
        "Unless you choose Unlimited when starting a game, each player may only create a few " +
        "timelines. After that they can't branch any more: moves into the past are no longer " +
        "possible, so they can't attack a king's past either.",
    "Active timelines" to
        "Each player may have only one more active timeline than the opponent. Extra timelines are " +
        "faded and don't hold back the present. An arrow at the end of the present means " +
        "your next new timeline would be active, so branching into the past would pull the " +
        "present back with it.",
    "Check and mate" to
        "You can't submit a turn that lets the opponent capture any of your kings (or other royal " +
        "pieces), now or in the past. A red ! marks a timeline whose advancement would let a king be captured. With no " +
        "way to move the present without leaving a king attacked you are checkmated, or " +
        "stalemated if no king is threatened. After the game you can still try the loser's " +
        "moves to see why.",
    "AI opponent" to
        "In AI opponent (below the menu) you can connect a language model: Gemini with your API key, " +
        (if (OnComputer) "or a model on this computer (LM Studio or Ollama). Choose it " else "a model on your computer (LM Studio or Ollama), or one downloaded to this device. Choose it ") +
        "as your Opponent under Singleplayer to play it: it picks one of the legal turns the engine finds and says " +
        "something about it. Under Puzzles it can also design puzzles; the engine checks each one " +
        "really is mate in one turn, and makes one itself if the AI's don't work out.",
    "Playing a friend" to
        "Invite a friend gives you a link to send. When your friend opens it on their phone, tablet or PC and " +
        "gives their name, the game begins; without the app, the link shows a code they can type " +
        "under Join a friend. The names you both give are shown to each other in that game. " +
        "Undo only takes back moves you haven't submitted. If either of you leaves, the game " +
        "waits: Continue game with a friend picks it up again.",
    "Madness" to
        "Chess with time travel is madness 1: Strange. Each mode you switch on, the Inferno, Quantum, " +
        "Possession, Looking Glass, The Crumbling, Treachery, Paradox or Amnesia, adds one: with one the game is Unhinged, with two it's Raving mad, " +
        "with three it's Possessed, with four it's Crumbling, with five it's Paradoxical, with six you're Beside yourself, with seven there's Nobody home, and with all eight it's Forgotten.",
    "The Inferno" to
        "If you start a game with the Inferno switched on, a piece that's taken goes to the Inferno. " +
        "Tap Descend to go after it (with several taken, a scroll asks which one you seek): there you " +
        "solve trials, each a puzzle to checkmate in one turn, while the game goes on. A pawn needs one " +
        "trial, a knight or bishop two, a rook three and a queen four; tap your pieces at the top of " +
        "the Inferno to switch between them. A piece that has passed its trials returns at the start of your turn, on a square " +
        "where it can't be taken straight away. While it's your turn on the board you have 90 seconds " +
        "there per turn; while your opponent thinks, the clock stops. Online, you each have your own " +
        "Inferno, and a piece that returns appears on both screens. If the game ends while you're " +
        "in the Inferno, you'll be told.",
    "Quantum" to
        "If you start a game with Quantum switched on, a piece can split instead of moving: select it, " +
        "tap Split, then tap two empty squares it could move to on its board. Two halves stand there, " +
        "marked ½, and only one is really there. Kings, royal queens, pawns and halves can't split. A " +
        "half moves, blocks and gives check like a whole piece. It's measured when it's attacked, when " +
        "it captures and when it leaves its board: a coin toss at the end of the turn says whether it " +
        "was the real one. If it was, it becomes whole and the other half vanishes. If not, it vanishes and " +
        "the other becomes whole, so an attacker lands on an empty square, and a half that was " +
        "capturing or travelling wasted its move. Your king has to be safe whichever way the coin " +
        "falls. Undoing a turn and playing it again gives the same result. Only a piece that was " +
        "really there goes to the Inferno.",
    "Possession" to
        "If you start a game with Possession switched on, a piece that captures becomes what it took, and " +
        "stays on its own side, until it captures again. A pawn that takes a queen is a queen, and a queen that takes a pawn " +
        "is a pawn. Taking en passant counts too. Kings never change, nor do royal queens. A pawn that captures on " +
        "the last rank becomes what it took; one that gets there without capturing becomes a queen, as always. " +
        "A changed piece counts as having moved, so a new pawn can't go two squares and a new rook can't castle. " +
        "A piece taken with the Inferno switched on goes there as what it was at that moment, with that piece's " +
        "trials. With Quantum, a piece only changes if the capture really happens, so a half that's involved is " +
        "measured first, at the end of the turn. If the square was empty after all, the piece stays what it was, " +
        "but a pawn on the last rank becomes a queen. If the half that captured wasn't really there, it vanishes, " +
        "and the other half becomes whole and stays what it was.",
    "Looking Glass" to
        "If you start a game with Looking Glass switched on, a piece that moves to another board, in the past or on " +
        "another timeline, comes out as its reflection. A knight becomes a unicorn, and a unicorn a knight; a rook " +
        "becomes a dragon, and a dragon a rook. It happens at every crossing, there and back alike. All other pieces stay what " +
        "they are, and moves on a piece's own board change nothing. Unicorns and dragons can only move by leaving their " +
        "board, so they always come out as knights and rooks; how they move is under Fairy pieces. A swapped piece counts as " +
        "having moved, so a new rook can't castle. With Possession, a piece that captures as it crosses becomes what it took " +
        "instead. With Quantum, a half that crosses is measured, and swapped only if it was really there: if not, the " +
        "other half stays what it was.",
    "The Crumbling" to
        "If you start a game with The Crumbling switched on, boards lose squares as turns go by. From turn 11 the outermost " +
        "ring is gone, and from turn 21 the next one too; the 4 by 4 squares in the middle always stay. Squares are cracked " +
        "on the two turns before they go. It goes by each board's own turn, so all timelines crumble alike and boards in the past " +
        "keep the squares they had. A piece on a square that goes falls, and is gone for good: it hasn't been taken, so it " +
        "doesn't go to the Inferno. The ground holds under a king or royal queen until it moves away, and it can be captured there " +
        "as anywhere else. Nothing can cross a missing square or land on one, nor move to a square that will be gone by the " +
        "time it arrives, half a move later. Pawns become queens on the last rank that's still there, also when the rank beyond theirs " +
        "falls. There's no castling once the back rank is going. With Quantum, if one half falls, the other becomes whole. With " +
        "Possession, a piece that takes a pawn on the last rank becomes a queen.",
    "Treachery" to
        "If you start a game with Treachery switched on, a piece you neglect goes over to the other side. It wavers, with a broken ring " +
        "around it, while an enemy piece attacks it and none of yours defends it, both counted on its own board only. If it wavers " +
        "when you play that board and still does afterwards, it turns, and is your opponent's from then on. So you always have a move to save it: move " +
        "it, defend it, or stop the attack. All pieces are judged at once, before any turns. The same goes for a board in the past when " +
        "you move there: pieces of yours that wavered on it turn on the new timeline. Kings and royal queens never turn. A piece that turns can attack your " +
        "king straight away: if it would, you're in check, and have to do something about it. A piece that turned counts as having moved, " +
        "and if it's captured with the Inferno switched on, it goes there as a piece of the side it was on. With Quantum, halves never turn. With The Crumbling, " +
        "pieces fall first, and then the rest are judged.",
    "Paradox" to
        "If you start a game with Paradox switched on, a piece taken in the past can't have a future. Take a piece on a board in the past, " +
        "and if it has stood on the same square ever since on that timeline, it starts to fade on the timeline's latest board, when your turn ends. Its owner " +
        "has one chance to save it: the piece that moves is safe. If they play that board with any other piece, " +
        "it vanishes. Until then a fading piece is as good as any: it blocks, takes, can be taken and gives check. " +
        "Kings and royal queens don't fade. A piece that vanishes was never there, so it doesn't go to the Inferno. " +
        "With Quantum, halves don't fade, and a capture only counts if it turns out to have happened. " +
        "Once you've made all the timelines you may, you can't go back to take anything, so the " +
        "more timelines a game allows, the more paradoxes there are.",
    "Amnesia" to
        "If you start a game with Amnesia switched on, you only see your own pieces and the squares they can reach, on every board. " +
        "The rest is grey, and whatever stands there isn't shown: not even on boards in the past, which you've forgotten. If a pawn can't move, " +
        "the square in front of it is grey, and something is on it. What you see is settled as your turn begins: trying a move and taking it back " +
        "shows nothing new. If your king is in danger, you're told so, and it's marked. If you can't see the attacker, you're not told where it is. " +
        "A turn that leaves your king to be captured is refused, as always. The move list forgets the other side's moves. " +
        "Nothing else changes, and once the game is over you see everything. " +
        "In pass and play the board is covered while you pass the device on. The computer sees the whole board, and so does an AI. " +
        "Online, your friend's app hides your pieces from them, but it does have them: play with a friend you trust.",
    "Fairy pieces" to
        "Some variants, and Looking Glass, add pieces drawn as lettered discs. S, princess: a rook or bishop move. " +
        "U, unicorn: equal distance along exactly three dimensions. D, dragon: equal distance " +
        "along all four. W, brawn: a pawn that can capture one step along any diagonal that " +
        "includes a forward step (rank or timeline) and no backward one. Y, royal queen: moves " +
        "like a queen but is royal, so it must be protected like a king. C, common king: moves " +
        "like a king but isn't royal, so it may be attacked or lost.",
)
