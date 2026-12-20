# Xvm

**Xvm 1.2.1** — Android app foundation by **piiZx**.

## Current build
- Native Android application using Kotlin and Jetpack Compose.
- Local session profiles for Windows, macOS, Linux, and Android Emulator.
- Workspace, session creation, About page, bug report, and channel links.
- GitHub Actions workflow builds a debug APK.

## Important backend note
This repository currently contains the Android client foundation only. It does **not** host or provide persistent virtual machines. Live desktop/Android streaming, remote input, VM lifecycle management, and persistent storage require a separately deployed backend and compute hosts. The app clearly reports that sessions are not connected until that backend exists.

## Build
Run:

```bash
gradle assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

Package: `com.piizxvm`
