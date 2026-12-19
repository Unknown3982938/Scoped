<p align="center"><img src="assets/logo/scoped-logo-512.png" width="128" alt="Scoped logo"></p>

# Scoped

Design your own crosshair and put it in front of your game. Native Android app built with Kotlin and Jetpack Compose.

## What it does

**Design**
- Draw with pen, line, rectangle, ellipse and text tools, or import a transparent PNG like the custom sights on PC
- Mirror symmetry (left/right, up/down, 4-way), snap to grid, undo/redo, colour swatches including a soft shadow for outlines
- Preview on checker, dark, light and terrain backdrops so you can judge contrast before you play
- Export a transparent, centred 1024 x 1024 PNG at any time
- Two example sights are added on first launch (**Ring & Dot** and **Mil-Dot Ranger**); they are normal editable projects

**Play**
- **Overlay**: your sight is drawn in the middle of the screen over any app. It is click-through, so every touch still reaches the game
- **Floating tuner**: size, opacity and 1/3/10 px nudge pad (hold to repeat) to line the sight up with the game's aim point, plus a sight switcher
- **Edge docking**: drag the tuner fast to a screen edge (or tap the chevron) and it slides away, leaving a small notch. Tap the notch or pull it toward the middle to bring the tuner back; drag it up or down to slide it along the edge
- **Quick Settings tile**: switch the overlay on or off from the notification shade without leaving the game
- **Notification controls**: sight on/off, open tuner, stop
- **Launch game**: pick War Thunder Mobile once (auto-detected by name) and start it with the overlay from the home screen
- **Only show in game** (optional): hides the sight and tuner while another app is in front. Uses Android's Usage access permission and only learns the foreground app's package name

## How the overlay works

Scoped uses Android's standard "Display over other apps" permission and three small overlay windows: the sight (click-through), the tuner (sized exactly to the panel, so the rest of the screen stays playable) and the edge notch. It does not read, modify or inject into the game.

Notes:
- On Android 12 and newer, the system only lets touches pass through another app's overlay when its window opacity is 80% or lower, so the sight's maximum on-screen opacity is capped just under that. This is an OS rule, not a setting.
- Overlays can be restricted by a game's own rules. Check them before playing online.
- Some phones need "Display over other apps" and "Autostart / battery unrestricted" enabled so the overlay is not stopped in the background.

## Project files

Projects are stored as small JSON files in the app's private storage. All drawing goes through one renderer (`SightRenderer.kt`), so the editor, the PNG export, the gallery thumbnails and the in-game overlay always match.

Overlay code lives in `app/src/main/java/com/scoped/app/overlay/`:

| File | Role |
| --- | --- |
| `OverlayService.kt` | Foreground service, window management, docking, persistence |
| `OverlayViews.kt` | Click-through sight view, drag host, edge notch |
| `TunerPanel.kt` | The Compose tuner shown in game |
| `OverlayOwner.java` | Lifecycle owner so Compose can run inside a Service |
| `ScopedTileService.kt` | Quick Settings tile |
| `GameTools.kt` | Permissions, game finder/launcher, foreground-app watcher |

## Build configuration

- Kotlin + Jetpack Compose
- Minimum Android API: 26 (Android 8.0)
- Compile / target SDK: 35
- JDK 17 / Gradle 8.11.1
- GitHub Actions debug APK build

## Build locally

Requirements:
- JDK 17
- Android SDK with API 35 installed
- Gradle 8.11.1

Run:

```bash
gradle :app:assembleDebug
```

APK output:

```text
app/build/outputs/apk/debug/app-debug.apk
```

## GitHub Actions

The workflow in `.github/workflows/android.yml` builds a debug APK and uploads it as the `scoped-debug-apk` workflow artifact.

## Release signing

The CI workflow currently produces a **debug APK for testing**. It does not publish a production release. Before publishing stable APK releases, configure a private release keystore using protected GitHub Actions secrets. Never commit the keystore or its passwords to the repository.

## Scope

Scoped is a general-purpose graphics editor. This repository contains no game integration, external overlay, screen capture, or accessibility service.
