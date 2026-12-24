# 6. The benchmark gives models no help

Date: 2026-12-24

## Context

The game should also measure how well language models reason. In the app, a model chooses from ten
turns the engine found, best first, with checkmates marked ([ADR 4](0004-language-models-choose-from-the-engines-turns.md)).
That makes a good opponent and a useless test: always answering "1" plays as well as the engine.

## Options

- **An MCP server.** Any AI app could join a game, but each brings its own prompts, tools and
  retries, so two scores couldn't be compared.
- **A mode in the app.** Runs take hours and need API keys and files that belong on a computer.
- **A command-line program that asks each model itself.** Chosen.

## Decision

- `bench/` is a JVM module on top of `:engine`. Every model gets the same rules, the whole position,
  past boards included, and writes its own turn.
- A turn that can't be played gets one more try. `MoveText` gives two explanations of what's wrong:
  puzzle designers see the one that lists legal moves, and the benchmark uses the one that doesn't.
- The computer's strength is limited by positions looked at, not by time, so it's the same on any PC.
- What can't be blamed on the model isn't: a lost connection means *not run*, and a mate the engine
  can't settle means *unjudged*. A refusal does count as a failure, and is never passed to another model.

## Consequences

- Every question holds the whole position and nothing else, so a run can stop and resume anywhere.
  The model can't build on what it thought in earlier turns.
- Any change to what a model reads must raise `Rules.VERSION`: results from before and after can't be
  compared, and the program refuses to mix them.
- Puzzle sets come from a seed. A published set may end up in training data; a new seed makes one that
  hasn't.
- Claude is called through Anthropic's library, a dependency of `bench/` only.
