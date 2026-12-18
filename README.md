# Scoped

Native Android graphics-editor project built with Kotlin and Jetpack Compose.

## Current implementation

- Separate Home and full-screen Workspace environments with landscape activity orientation
- Scrollable workspace controls and compact property/tool panels on narrow screens
- Checkerboard canvas background to make transparency visible
- PNG import through Android's document picker (`image/png`)
- PNG decoding with alpha transparency preserved
- Image selection, drag movement, and resizing
- Pan and pinch zoom
- Pen, line, rectangle, ellipse, and text tools with white, red, green, and yellow ink
- Layer listing and removal
- Saved project library; projects and embedded image data persist in the app's private storage
- Editable `.scoped` project files can be imported and exported through Android's document picker
- Transparent 1024 × 1024 PNG export through Android's document picker
- Optional user-enabled, non-interactive sight overlay window with a size control and a foreground stop notification
- Movable overlay toolbox for orthographic center guide, reticle centering, fine position nudges, size, and opacity

## Project and game workflow

Create a named project, edit it, and use **SAVE** to keep an editable project on the device. Saved projects appear in the Home screen's project list. **PROJECT FILE** exports an editable `.scoped` document that can be moved to another device and opened with **IMPORT PROJECT**. Use **EXPORT PNG** to create a transparent, centered 1024 × 1024 image.

**OVERLAY** asks the user to grant Android's “display over other apps” and notification permissions, then shows the current sight centered above other apps. Its movable toolbox toggles a center orthographic guide, resets to center, nudges the sight, and adjusts size and opacity. The sight window is touch-through; only the toolbox receives touch input. It does not read the screen, automate gameplay, modify game files, or bypass protections. Use the in-app control or foreground notification to stop it. Some games block overlays or disallow them under their rules; check the game/platform policy and use only where permitted. There is no documented War Thunder Mobile custom-sight import interface in this project, so the overlay is an optional presentation method rather than a guaranteed game integration.

The app does not request broad storage access. Android's system document picker grants access only to the project or PNG file the user chooses.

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

Scoped is a general-purpose graphics editor. It has no documented War Thunder Mobile import/API integration; the optional Android overlay is separate, user-controlled, and uses no screen capture or accessibility service.
