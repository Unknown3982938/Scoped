# Scoped

Native Android graphics-editor project built with Kotlin and Jetpack Compose.

## Current implementation

- Separate Home and full-screen Workspace environments
- Landscape activity and immersive workspace mode
- Checkerboard canvas background to make transparency visible
- PNG import through Android's document picker (`image/png`)
- PNG decoding with alpha transparency preserved
- Image selection, drag movement, and resizing
- Pan and pinch zoom
- Pen, line, rectangle, ellipse, and text tools with white, red, green, and yellow ink
- Layer listing and removal
- Saved project library; projects and embedded image data persist in the app's private storage
- Transparent 1024 × 1024 PNG export through Android's document picker

## Project and game workflow

Create a named project, edit it, and use **SAVE** to keep an editable project on the device. Saved projects appear in the Home screen's project list. Use **EXPORT PNG** to create a transparent, centered 1024 × 1024 image that can be copied to another device or used in software that accepts custom sight images.

The project has no documented War Thunder Mobile import interface to target. Scoped does not modify game files, inject an overlay, or bypass game protections; whether the exported PNG can be loaded in-game depends on an officially supported import method for the game and platform. Project files are currently app-private and are not independently exported.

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
