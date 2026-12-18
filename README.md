# Scoped

Native Android starter project for Scoped.

## Initial configuration

- Kotlin + Jetpack Compose
- Landscape activity
- Minimum Android API: 26 (Android 8.0)
- Compile / target SDK: 35
- Gradle build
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

Push this repository to GitHub. The workflow in
`.github/workflows/android.yml` builds a debug APK and uploads it
as a workflow artifact.

## Release signing

The CI workflow currently produces a **debug APK for testing**.
It does not publish a production release.

Before publishing stable APK releases, create a private release
keystore, store its credentials as protected GitHub Actions secrets,
and configure a dedicated signed-release job. Never commit the
keystore or its passwords to the repository.

A debug APK generated on a hosted runner may use a different debug
signing key on another run, so it is not suitable as a long-term
upgrade channel.

## Project structure

```text
app/
  src/main/
    java/com/scoped/app/
      MainActivity.kt
    AndroidManifest.xml
.github/
  workflows/
    android.yml
```

## Scope

This repository is an application foundation only. It contains no
game integration, external overlay, screen capture, or accessibility
service.
