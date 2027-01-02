# MRPC Monorepo — Agent Guide

## Layout & Ownership Boundaries

Each subtree is self-contained with its own build system and dependencies so work (including parallel agents in separate git worktrees) stays isolated:

- `spec/` — Protocol specification. Treat changes here as contract changes before updating implementations.
- `apps/android/` — Enlight Android app (`io.asherman.enlight`, debug suffix `.debug`). Includes `:mrpc-java` and `:mrpc-android` from `../../libs/android/` via `settings.gradle`.
- `libs/android/` — Java/Android MRPC client (`net.vector57.mrpc`, `net.vector57.android.mrpc`).
- `libs/node/` — Node.js MRPC client + Matter-to-MRPC bridge (`scripts/bridge.js`, `Dockerfile`).
- `libs/python/` — Python MRPC library.
- `libs/esp/` — Embedded ESP8266/ESP32 MRPC library.
- `libs/embedded-json/` — Lightweight embedded JSON library used by `libs/esp`.

## Build & Test Commands

### Android (`apps/android`)
System `JAVA_HOME` on Windows may point to JDK 8, which cannot run Gradle 8.11 / AGP 8.9. Always set JDK 21 (Android Studio JBR) and `ANDROID_HOME`:
```powershell
$env:JAVA_HOME = "C:\Program Files\Android\Android Studio\jbr"
$env:ANDROID_HOME = "C:\Users\Vector\AppData\Local\Android\Sdk"
.\gradlew.bat -p apps/android assembleDebug
```
- Debug builds use `applicationIdSuffix ".debug"` so they install side-by-side with production `io.asherman.enlight`.
- `MRPCActivity` sets `FLAG_KEEP_SCREEN_ON` in debug builds and handles Android 15 (`targetSdk 35`) edge-to-edge insets with `ActionBarOverlayLayout`.

### Node.js / Matter Bridge (`libs/node`)
```bash
cd libs/node
npm install
npm run bridge -- --storage-path=.data --log-level=INFO
```

### Samsung Frame TV Art Mode (`libs/node/scripts/frame-art.js`)
Run with **Bun** (Node 22's built-in undici `WebSocket` stalls on `com.samsung.art-app`). Requires `ffmpeg`/`ffprobe` on `PATH` for `upload` (auto-crops/scales to `3840x2160`):
```powershell
bun libs/node/scripts/frame-art.js list
bun libs/node/scripts/frame-art.js status
bun libs/node/scripts/frame-art.js select MY_F0008
bun libs/node/scripts/frame-art.js upload path\to\photo.jpg --crop-y 0.85
```

## UI Design System (`apps/android`)
- Always-dark charcoal palette: `#161819` (canvas/inputs), `#1b1d1e` (background), `#242729` (cards), `#2b2f32` (hover/pressed).
- Forest + neon green accents: `#3f8946` (primary forest), `#175c35` (dark forest / app bar gradient end), `#0cce61` (active neon green), `#285c31` (active tile fill).
- Text: `#f1f3f5` (headings), `#dadde1` (body), `#9aa0a6` (muted).
- Cards: `12dp` radius, `1dp` subtle hairline border, `3–3.5dp` wrapped top green accent border.
