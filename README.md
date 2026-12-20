# Xvm

**Xvm 1.2.1** — Android app by **piiZx**.

## Android app
- Native Android application using Kotlin and Jetpack Compose.
- GitHub Device Flow sign-in with encrypted token storage using Android Keystore.
- Creates a Linux Codespace owned by the signed-in GitHub user through the Codespaces REST API.
- Stores the created Codespace in the local session list; remote desktop connection still requires opening the Codespace and setting the private forwarded port URL.
- Workspace, session creation, About page, bug report, and channel links.
- GitHub Actions workflow builds a debug APK.

## GitHub Codespaces Linux desktop

This repository now includes a Codespaces development container that starts an XFCE Linux desktop and exposes it through noVNC on port **6080**.

1. Open [Create Xvm Codespace](https://github.com/codespaces/new?repo=minfly123%2FXvm).
2. Create the Codespace using an available machine type.
3. Wait for the container to finish building. The forwarded **Xvm Linux Desktop** port should open automatically. If it does not, open the Ports panel and open port 6080.
4. Sign in to GitHub if prompted. The port is configured as private.

The Linux desktop runs inside a GitHub Codespaces VM. Codespaces usage and storage are subject to the account's included quota, billing settings, and inactivity timeout. It is not an always-on free VM.


## Connecting from the Android app

1. Sign in using the GitHub button. Xvm uses Device Flow; enter the one-time code on GitHub and approve the requested `codespace`, `read:user`, and `offline_access` scopes.
2. Tap **Tambah Sesi** and create a Linux session. Xvm creates the Codespace under the signed-in user's GitHub account.
3. Open the session and tap **Buka Codespace**. After the Codespace is ready:

4. Open the **Ports** tab in Codespaces.
5. Find port **6080** labeled **Xvm Linux Desktop**.
6. Copy its forwarded HTTPS address (the host ends in `.app.github.dev`).
7. Return to Xvm, paste the address, and tap **Buka layar desktop**.
8. Sign in to GitHub in the browser if asked.

Keep the port **Private**. Do not paste GitHub access tokens into Xvm, and do not make the desktop port public. Private forwarded ports require GitHub authentication. See [GitHub's port-forwarding guide](https://docs.github.com/en/codespaces/developing-in-a-codespace/forwarding-ports-in-your-codespace).

## Important limitations
- Xvm currently provisions Linux Codespaces only. Android Emulator streaming, Windows, and macOS sessions are not implemented.
- The remote screen currently opens the private noVNC URL in the device browser; an embedded in-app remote-control viewer is not yet implemented.
- The requested 5-hour daily limit is not yet enforced. A reliable per-GitHub-account limit across reinstalls/devices requires a trusted backend usage ledger; a client-only timer is not tamper-resistant.
- OAuth token refresh after the short-lived access token expires is not yet implemented; users may need to sign in again.
- GitHub Actions is used to build the APK; it is not used as a permanent VM host.
- Never put a GitHub personal access token or OAuth secret directly in the Android app or repository.

## Build Android APK

Run:

```bash
gradle assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`.

Package: `com.piizxvm`
