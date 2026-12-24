# Madness Chess on Windows

Date: 2026-12-25. Approved in conversation.

## Why

The game should be playable on a PC as well as on a phone, and stay one game: a change made once
should reach both.

## Goals

- A Windows installer with a Start menu entry and the game's icon. Nobody needs to install Java.
- Everything in the phone app: the computer, pass and play, online games, puzzles and generated
  puzzles, the Inferno, Quantum, variants, light and dark, Continue game.
- A resizable window that remembers its size and position, with the wide layout tablets have. F11
  switches full screen, and Esc goes back as Back does on a phone.
- PC and phone players can play each other online. On the PC an invitation is copied, and one is
  joined by pasting its link or code.
- The AI opponent and puzzle designer with Gemini, or a server such as LM Studio or Ollama. API keys
  are encrypted for the Windows account.
- The Android app looks and plays as before, and saved games, progress, settings and keys survive
  the update.

## Not now

- Downloading AI models inside the PC app: LM Studio and Ollama do that.
- Invitation links that open the PC app; macOS and Linux; syncing saved games between devices.
- Signing the installer, which takes a paid certificate. Windows may warn about an unknown publisher.

## Approaches

- **Shared code with Compose Multiplatform.** The screens and game logic move to a common module that
  the Android and Windows apps use. The move touches the phone app. **Chosen**: one game to maintain.
- **A desktop copy of the screens.** The phone app stays as it is, but every later change is made twice.
- **An Android emulator.** No new code, but heavy, and not a PC app.

## Constraints

- `:engine` keeps depending on the Kotlin standard library only.
- The Android application id, preference names and keys, file names and key alias don't change.
- Existing tests move with the code they test and aren't weakened.
- Nothing is published, pushed or merged without a yes.

## Left to the builder

Module names, how the few Android-only parts are put behind interfaces, where Windows keeps the
files, and the packaging settings.
