# 7. Android and the PC share their screens

Date: 2026-12-25

## Context

The game should be playable on a Windows PC, and stay one game: a change made once should reach both.
The screens and the logic behind them were in the Android app.

## Options

- **A copy of the screens for the PC.** The Android app stays untouched, but every later change is
  made twice.
- **An Android emulator.** No new code, but heavy, and not a PC app.
- **Shared code with Compose Multiplatform.** Chosen.

## Decision

- `:shared` holds the screens, `GameViewModel`, online play and the AI opponents. `:app` and
  `:desktop` start it.
- What differs between the two is behind `Platform` (settings, files, encryption, on-device models) and a
  few `expect` functions in `PlatformUi.kt` (animations, Back, the piece font, words such as "tap").
- The Android app keeps its preference names, files and key alias, so an update finds everything it saved.
- On the PC, API keys are encrypted by Windows for the signed-in account (DPAPI).
- The installer brings its own Java, needs no administrator, and isn't signed: a certificate costs
  money, so Windows may warn about an unknown publisher.

## Consequences

- `GameViewModel` can now be tested without a device, and is.
- Compose versions have to suit both Compose Multiplatform and Android.
- The PC app has no on-device models or invitation links that open it: LM Studio and Ollama serve
  models, and an invitation is pasted.
- Some tests need Windows, so CI has a Windows job.
