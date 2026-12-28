# Glossary

The game's own words, as the code uses them.

- **Multiverse**: every timeline of boards in a game. **Present**: the earliest timeline end a player must move on.
- **Game kind** (`GameKind`): who plays the other side: pass and play, the computer, an AI, a friend online, or a puzzle.
- **Local side** (`GameMode.localSide`): the side played on this device for the whole game; none in pass and play or a puzzle.
- **Player side** (`GameSession.playerSide`): the side whose player is at the device now: the local side, or in pass and play, the side to move.
- **Player's turn / opponent's turn**: whether someone at this device is to move, or the computer or the friend online is.
- **Opponent** (`Opponent`): who plays the computer's side: the engine, or a language model choosing among the engine's best turns.
- **Inferno**: a rule where taken pieces go to the Inferno, and their owner can win them back.
- **Soul**: a piece taken in a game with the Inferno. It is **freed** when it returns to the board.
- **Trial**: a puzzle solved in the Inferno to win back a soul; more valuable pieces need more.
- **Inferno progress** (`InfernoProgress`): this device's trials passed for each soul, and the time left in the Inferno this turn. It belongs to the device, not the game (see [ADR 0001](docs/adr/0001-inferno-progress-belongs-to-the-device.md)).
- **Waiting soul** (`WaitingSoul`): a soul of the player side still in the Inferno, with its trials passed.
- **Quantum**: a rule where a piece can split and stand in two places at once.
- **Half** (`Piece.isHalf`): one of the two pieces a split leaves, sharing a pair number on their board. Only one is really there; its **twin** is the other.
- **Measurement** (`Measurement`): finding out whether a half is really there, when it's attacked, captures or leaves its board. It stays open until the turn is submitted (see [ADR 0005](docs/adr/0005-measurements-wait-for-the-end-of-the-turn.md)); a **collapse** (`Collapse`) is what it found.
- **Roll**: the random number the relay adds to an event of a Quantum game, which decides its measurements. On one device, the game's own seed does.
- **Possession**: a rule where a piece that captures becomes the type it took, on its own side. Royal pieces never change.
- **Looking Glass**: a rule where a piece that **crosses**, landing on another board in the past or on another timeline, is swapped for its **reflection** (`PieceType.reflection`): knight and unicorn, rook and dragon.
- **The Crumbling** (`Crumbling`): a rule where boards lose their outer ring of squares at turn 11 and the next at turn 21. What stands there **falls**, except a royal piece. A square is **cracked** on the two turns before it goes. Every new board is **finished** (`GameState.finished`) by this rule as it's made.
- **Treachery**: a rule where a piece that **wavers** (`waverers`), attacked and undefended on its own board, when its side plays the board and still does afterwards, **turns**: it goes over to the other side on the new board.
- **Paradox**: a rule where a piece taken on a board in the past, that has stood on the same square ever since on that timeline, starts **fading** on its latest board when the turn ends. A fading piece **vanishes** from the next board its side makes by playing that one, unless it's the piece that moves.
- **Amnesia**: a rule where a player sees only their own pieces and the squares those could reach as the turn began: their **sight** (`Sight`). It changes what's shown and nothing else.
- **Mode**: an optional rule that changes the game itself: the Inferno, Quantum, Possession, Looking Glass, The Crumbling, Treachery, Paradox or Amnesia. (`GameMode` is wider: everything chosen when starting a game.)
- **Madness** (`GameMode.madness`): 1 for a game as it comes, and 1 more for each mode: Strange, Unhinged, Raving mad, Possessed, Crumbling, Paradoxical, Beside yourself, Nobody home, Forgotten.
- **Online event** (`OnlineEvent`): one step of an online game: a turn, an ending, or a soul freed. The relay keeps the game's events in order.
- **Online sync** (`OnlineSync`): where this device stands in the relay's events: how many it has played, and the one it sent that hasn't come back yet.
- **Platform** (`Platform`): what the shared code asks of the device it runs on: files, settings, encryption, on-device models. Android and the PC each have one (see [ADR 0007](docs/adr/0007-android-and-the-pc-share-their-screens.md)).
- **Relay**: the Cloudflare Worker online games meet through (`relay/`).
- **Benchmark** (`bench/`): scores language models on puzzles and games they play without help (see [ADR 0006](docs/adr/0006-the-benchmark-gives-models-no-help.md)).
- **Puzzle set** (`PuzzleSet`): the puzzles every model in a benchmark gets, made from a seed, in three **groups** (`Group`) by how hard they are.
- **Unjudged**: a benchmark puzzle where the engine couldn't settle whether the turn was mate. **Not run**: one whose answer never came.
