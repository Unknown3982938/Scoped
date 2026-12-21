<p align="center"><img src="assets/logo/scoped-logo-512.png" width="128" alt="Scoped logo"></p>

# Scoped

Design your own crosshair and put it in front of your game. Native Android app built with Kotlin and Jetpack Compose.

> **Unofficial fan project.** Scoped is not made, endorsed, sponsored or approved by Gaijin Entertainment or anyone connected to War Thunder or War Thunder Mobile. All game names and trademarks belong to their owners. See [Disclaimer](#disclaimer) before you use it.

## What it does

**Design**
- Draw with pen, line, rectangle, ellipse and text tools, or import a transparent PNG
- Import the artwork of a text `.blk` sight file (lines, quads and glyph shapes only, drawn in one colour)
- Recolour an imported image with the palette
- Mirror symmetry, snap to grid, undo/redo, colour swatches including a soft shadow for outlines
- Preview on checker, dark, light and terrain backdrops
- Export a transparent, centred 1024 px PNG at any time
- Two example sights are added on first launch (**Ring & Dot** and **Mil-Dot Ranger**); they are normal editable projects

**Play**
- **Overlay**: your sight is drawn in the middle of the screen over any app. It is click-through, so every touch still reaches the game
- **Floating tuner**: size, opacity and nudge pad to line the sight up with the game's aim point, plus a sight switcher
- **Edge docking**, **Quick Settings tile** and **notification controls** for switching things without leaving the game
- **Launch game**: pick the game once and start it with the overlay from the home screen
- **Only show in game** (optional): hides the sight while another app is in front. Uses Android's Usage access permission and only learns the foreground app's package name

## Optional features

Every feature in this section is **off by default**. You turn each one on yourself.

### Screen reading (recommended)

Shows the sight only while you are scoped, so it does not sit over the main menu.

- Reads the colours of one small box on the screen that you place yourself (the "Reading zone"). It compares them with two samples you captured, scoped and not scoped.
- Everything stays on the phone. Pixels are averaged in memory and thrown away. No image is saved, recorded or sent anywhere, and the app has no network permission.
- Capture is either Android's screen-capture permission (fast) or the accessibility screenshot call (slower, works while a screen recorder is running, Android 11 and newer).
- Settings: reading zone, tolerance, "Check every" (0 to 250 ms, with a warning below 5 ms) and "Confirm frames".
- Calibration is saved on the device and can be backed up to a file and restored.
- **Dynamic zoom** (separate, optional): follows the in-game zoom slider and scales the sight to match.

### Scope controls (Beta)

An overlay button placed over the game's own scope button that passes your tap through using Android's accessibility service. It exists only as a convenience for reaching a button. It does one tap at the moment you tap, nothing else. It is the most invasive feature here, and it is labelled Beta because it can be unreliable. **Direct touch** mode removes the button and leaves every touch to the game.

## Disclaimer

Read this before you play online.

1. **No affiliation.** Scoped is an independent hobby project. It has no connection to Gaijin Entertainment.
2. **No guarantee of acceptance.** Nobody can promise that a game's publisher will allow a particular overlay, screen-reading or accessibility tool. Gaijin's Terms of Service, user agreement and fair-play rules decide that, and they can change at any time. **Read them yourself before you use Scoped, and use it only if you are comfortable it fits.** Using this app, or any overlay, could still lead to action against your account. That risk is yours.
3. **What Scoped does not do.** It does not read, modify, patch or inject into the game, its files or its memory. It does not connect to the game's servers. It does not read other players' data. It does not give any information the player cannot already see on screen. It does not aim, fire, track targets or automate play.
4. **What Scoped does do.** It draws a picture over the screen. If you turn Screen reading on, it looks at the colours in one box on the screen. If you turn on Scope controls, it forwards your own tap through the accessibility service.
5. **Use at your own risk.** The software is provided "as is", without any warranty. The authors are not responsible for banned or restricted accounts, lost progress, lost items, crashes, battery or heat problems or any other loss.
6. **Ranked and competitive modes.** If a mode, event or server has stricter rules about third-party tools, follow them. When in doubt, leave the overlay off.
7. **Sights you import.** Make sure you have the right to use any sight, image or `.blk` file you import. Do not redistribute other people's artwork without their permission.
8. **Not for cheating.** Do not use Scoped to gain an unfair advantage or to break any game's rules. Bug reports and feature requests that aim at that will not be accepted.

If Gaijin, Google or any rights holder asks for changes or removal, they will be done.

## Permissions

| Permission | Why |
| --- | --- |
| Display over other apps | Draws the sight and tuner |
| Notifications and foreground service | Keeps the overlay running and lets you control it from the notification |
| Usage access (optional) | "Only show in game": learns which app is in front |
| Screen capture (optional) | Screen reading, fast mode. Android asks every time it starts |
| Accessibility service (optional) | Screen reading in recorder-friendly mode and Scope controls (Beta). Turn it on only if you use these |

There is no network permission. Nothing leaves your phone. Calibration backups are files you save yourself.

## How the overlay works

Scoped uses Android's standard "Display over other apps" permission and small overlay windows: the sight (click-through), the tuner (sized to the panel, so the rest of the screen stays playable) and the edge notch.

Notes:
- On Android 12 and newer, the system only lets touches pass through another app's overlay when its window opacity is 80% or lower, so the sight's maximum on-screen opacity is capped just under that. This is an OS rule, not a setting.
- Some phones need "Display over other apps" and "Autostart / battery unrestricted" enabled so the overlay is not stopped in the background.
- Screen Reading and Android's screen recording can not both use Android's screen-capture permission at once on every version. Use the "Works with screen recorders" capture method if you need to record.

## Project files

Projects are stored as small JSON files in the app's private storage. All drawing goes through one renderer (`SightRenderer.kt`), so the editor, the PNG export, the gallery thumbnails and the in-game overlay always match.

| File | Role |
| --- | --- |
| `overlay/OverlayService.kt` | Foreground service, window management, docking, scope logic |
| `overlay/OverlayViews.kt` | Click-through sight view, drag host, reading-zone box, edge notch |
| `overlay/TunerPanel.kt` | The Compose tuner shown in game |
| `overlay/ScreenReaderService.kt` | Screen capture and the scoped / not scoped detector |
| `overlay/ZoomTracker.kt` | Optional dynamic-zoom slider tracking |
| `overlay/GameInputAccessibilityService.kt` | Accessibility tap forwarding and screenshots |
| `overlay/CalibrationBackup.kt` | Save and restore calibration |
| `BlkSightImporter.kt` | Draws the artwork of a text `.blk` sight into an image |
| `overlay/GameTools.kt` | Permissions, game finder/launcher, foreground-app watcher |

## Build

- Kotlin + Jetpack Compose, minimum Android 8.0 (API 26), compile and target SDK 35
- JDK 17, Gradle 8.11.1

```bash
gradle :app:assembleDebug
```

APK output: `app/build/outputs/apk/debug/app-debug.apk`

### GitHub Actions

`.github/workflows/android.yml` builds a debug APK and uploads it as the `Scope.apk` workflow artifact. The version code is the workflow run number, so each build is newer than the last.

### Signing and updates

So a new APK installs over the old one without uninstalling, every build must use the same signing key. Create a keystore once and add three repository secrets (Settings, Secrets and variables, Actions):

| Secret | Value |
| --- | --- |
| `KEYSTORE_BASE64` | The keystore file, Base64 encoded |
| `KEYSTORE_PASSWORD` | Its password (used for the key too) |
| `KEY_ALIAS` | The key alias |

Without them the build falls back to a random debug key and updates will not install. Never commit the keystore or its passwords, and keep a private backup of both. If you lose them, nobody can update the app without uninstalling first. Do not change the app ID suffix.

## Licence

See [LICENSE](LICENSE).
