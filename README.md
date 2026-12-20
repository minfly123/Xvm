# Xvm

**Xvm 1.2.1** — Android app by **piiZx**.

## Android app
- Native Android application using Kotlin and Jetpack Compose.
- Local session profiles for Windows, macOS, Linux, and Android Emulator.
- Workspace, session creation, About page, bug report, and channel links.
- GitHub Actions workflow builds a debug APK.

## GitHub Codespaces Linux desktop prototype

This repository now includes a Codespaces development container that starts an XFCE Linux desktop and exposes it through noVNC on port **6080**.

1. Open [Create Xvm Codespace](https://github.com/codespaces/new?repo=minfly123%2FXvm).
2. Create the Codespace using an available machine type.
3. Wait for the container to finish building. The forwarded **Xvm Linux Desktop** port should open automatically. If it does not, open the Ports panel and open port 6080.
4. Sign in to GitHub if prompted. The port is configured as private.

The Linux desktop runs inside a GitHub Codespaces VM. Codespaces usage and storage are subject to the account's included quota, billing settings, and inactivity timeout. It is not an always-on free VM.

## Important limitations
- The Codespaces Linux desktop is a first working remote-desktop prototype; it is not yet connected end-to-end to the Android Xvm app.
- Android Emulator streaming, Windows, and macOS sessions are not implemented by this prototype.
- GitHub Actions is used to build the APK; it is not used as a permanent VM host.
- Never put a GitHub personal access token or OAuth secret directly in the Android app or repository.

## Build Android APK

Run:

```bash
gradle assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

Package: `com.piizxvm`
