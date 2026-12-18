# Scoped

Native Android graphics-editor project built with Kotlin and Jetpack Compose.

## Current implementation

- Separate Home and full-screen Workspace environments
- Landscape activity and immersive workspace mode
- Checkerboard canvas background to make transparency visible
- PNG import through Android's document picker (`image/png`)
- PNG decoding with alpha transparency preserved
- Image selection and drag movement
- Canvas pan and pinch zoom
- Image resizing controls in the Properties drawer
- Basic image-layer listing and image removal

## Current limitations

This is an early editor milestone. Project persistence, vector drawing tools, rotation, multiple image layers, undo/redo, and export are not implemented yet. Imported images currently remain in memory for the active workspace session and are not saved into a project file.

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
