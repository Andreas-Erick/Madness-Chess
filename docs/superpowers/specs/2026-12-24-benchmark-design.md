# Benchmark for language models: design

Date: 2026-12-24. Status: approved in conversation. The desktop app is a separate project, after this one.

**Why.** Multiverse chess is hard to reason about, and few models can have memorised it. Playing it
unaided should give scores that can be compared between models and published.

**Goals.** Every model gets the same positions and rules; the engine does the judging; a run can be
repeated and checked from its transcripts. **Non-goals.** MCP, AI-against-AI games, the Inferno, Quantum
and fairy pieces, a website, any change to the app. **Anti-goals.** Helping the model: no shortlist, no
legal moves listed, no engine move played for it.

## Approaches

1. **A command-line program beside the engine** (picked). It calls each model itself, so prompts, retries
   and scoring are the same for all.
2. **An MCP server.** Each AI app brings its own prompts, tools and retries, so scores can't be compared.
   Fine for casual play, and could be added later.
3. **Inside the Android app.** Runs take hours and need files and keys that belong on a computer.

## What it does

- One command on a PC, given a file listing the models. API keys come from environment variables and
  never reach the results. It talks to Claude, Gemini, and any OpenAI-compatible server (hosted or local).
- **Puzzles.** "Checkmate in one turn", generated from a seed and saved to a file, so all models get the
  same set and a new set can be made at any time. They are grouped by difficulty, from one timeline
  to several.
- **Games.** Full standard games against the computer, alternating colours.
- The model reads the rules and the whole position and writes its own turn.
- An unreadable or illegal turn gets one retry, told only what was wrong. A second one fails the puzzle or
  loses the game. A legal turn that isn't mate fails the puzzle at once.
- **Results.** A table with puzzles solved per group, game results, illegal turns, tokens and cost, and a
  transcript of every prompt and answer.

## Rules that keep it fair

- **The whole position.** Past boards are included, because pieces can travel to them, and so is which
  pawns, kings and rooks have moved, because that decides double steps and castling.
- **No leaks.** The engine's explanation of an illegal move lists where the piece can go. The benchmark
  leaves that part out.
- **Same opponent everywhere.** The computer normally thinks for two seconds, so it's stronger on a faster
  PC. Here it's limited by positions searched, on one thread, with seeded randomness.
- **Undecided isn't wrong.** If the engine can't settle whether a turn is mate within its budget, that is
  reported as unjudged and left out of the score.
- **Failures of the connection aren't the model's.** They are retried, then marked as not run, and a
  repeated command picks up where the last one stopped.
- Answers cut off by the output limit count as failures and are counted separately.

## My calls

- A new `:bench` module on top of `:engine`. Claude is called through Anthropic's Java SDK, the others
  through Java's own HTTP client.
- A refused answer is a failure, counted separately. It's never passed to another model, which the Claude
  API can do, because the score would then belong to two models.
- Three groups of puzzles: *one board* (a mate without time travel), *through time* (one timeline, every
  mate travels), and *several timelines*. In 99 generated puzzles they came up 20, 65 and 14 times.
- Prices are entered in the models file; without them the table shows tokens only.
- Models use their provider's default settings unless the file says otherwise.
- A game that reaches its turn cap counts as half a point and is listed as unfinished.
- Each player may create a limited number of timelines, so games stay a size that can be read.
- Results show the number of attempts beside each percentage, since small samples say little.
