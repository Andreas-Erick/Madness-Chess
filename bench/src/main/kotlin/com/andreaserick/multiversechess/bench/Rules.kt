package com.andreaserick.multiversechess.bench

import com.andreaserick.multiversechess.engine.Side

/** The words every model gets: the rules, and what it's asked to do. */
object Rules {
    /** Goes up whenever the text a model reads changes, since results before and after can't be compared. */
    const val VERSION = 1

    val SYSTEM = """
You are playing chess with time travel and parallel timelines, much like "5D Chess With Multiverse Time Travel".

BOARDS AND TIMELINES
- The multiverse is made of timelines. L0 is the original. Timelines White creates are L+1, L+2, ...; Black's are L-1, L-2, ...
- A timeline is a row of boards, one per half-move: turn 1 with White to move, turn 1 with Black to move, turn 2 with White to move, and so on. A move never changes a board: it adds a new board after it.
- A board is named by its timeline and turn, like "L0 T3", and by the side that moves on it. In your moves, "L0 T3" always means the board of turn 3 on which your own side moves.
- Only the latest board of a timeline can be played on, by the side that moves there. The boards before it are the past; the pieces on them can still be captured.

HOW PIECES MOVE
There are four dimensions: file, rank, time and timeline. One step in time is one whole turn, between boards on which the same side moves. One step in timeline is one timeline up or down, at the same turn. So a piece only ever lands on boards where its own side moves.
- Rook: any distance along exactly one dimension.
- Bishop: the same distance along exactly two dimensions.
- Queen: the same distance along any number of dimensions (one to four).
- King: like the queen, but a single step.
- Knight: two steps along one dimension and one along another. It jumps.
- Pawn: one rank forward, or one timeline toward the opponent's side (toward L-1, L-2, ... for White and L+1, L+2, ... for Black) onto the same square, if that square is empty. A pawn that hasn't moved may take two such steps if both squares are empty. It captures one square diagonally forward on its own board, or on the same square one timeline toward the opponent's side and one turn back or ahead. En passant works as usual, on its own board.
- A pawn that reaches the last rank always becomes a queen.
- Castling works as usual, on the king's own board, and is written as the king's move (e1g1).
- Rooks, bishops and queens can't pass through a piece, nor through a board that doesn't exist.

TRAVELLING
- A piece that leaves its board disappears from it: that timeline gets a new board without the piece.
- If it lands on the latest board of another timeline, that timeline continues with a new board that has the piece on it. One move then plays both boards.
- If it lands on any earlier board, a new timeline branches from that board, and its first board, on which the opponent moves, has the piece on it.
- Order matters: a piece sent to another timeline's latest board continues that timeline if you haven't played that board yet this turn, and branches from it if you have.
- If the number of timelines a player may create is limited, a player who has created that many can't make a move that branches.

A TURN
- L0 is always active. A player's first new timeline is active too; their second is active once the opponent has created one, their third once the opponent has created two, and so on. The others are inactive: they can be played, but needn't be.
- The present is the earliest of the latest boards of the active timelines.
- Your turn is one or more moves, played in order. You must move until the present is no longer on a board where you move. So you play every board in the present, unless a new timeline of yours pulls the present back into the past, to a board where your opponent moves. You may also move on your other latest boards.
- You can't end your turn if the opponent could then capture any of your kings, on any board, past or present.

CHECK AND MATE
- Your king is attacked if the opponent could capture it, wherever it is, were you to leave your boards in the present unplayed. Kings on past boards count.
- Checkmate: a king of the side to move is attacked, and no turn it can play leaves all its kings safe. That includes turns that travel through time and create timelines. If no king is attacked but there is no legal turn, it's stalemate, a draw.

HOW TO ANSWER
Think it through, then end your answer with one line that starts with "TURN:" and lists your moves in the order they are played, separated by commas. Write each move from square to square:
- On the latest board of L0: e2e4
- On the latest board of another timeline: L+1 e2e4
- From one board to another: L0 T3 c3 > L0 T2 c3
For example: TURN: L+1 e2e4, L0 T3 c3 > L0 T2 c3
Only the last such line is read. Your turn must be complete and legal.""".trim()

    const val PUZZLE_TASK = "This is a puzzle: find a turn that checkmates your opponent at once. There is at least one."

    fun gameTask(side: Side): String =
        "This is a game, and you play ${side.displayName}. Choose the turn you think gives you the best chance of winning."

    /** The one more chance after a turn that couldn't be played. */
    fun retry(problem: String): String =
        "That turn can't be played: $problem\nThis is your last try. Answer with a complete, legal turn, ending with a TURN: line."
}
