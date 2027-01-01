# Ghost Hunt — Android AR Horror

A Persian-first, offline-friendly AR ghost-hunting prototype built with Unity 6 and AR Foundation.

## Current prototype features
- AR Foundation / ARCore scene bootstrap.
- Random ghost manifestations with a timed escape window.
- Four selectable tools: flashlight, EMF, salt and spirit box.
- Camera-based ghost capture, XP, coins, levels and local save data.
- Spirit board with randomized Persian responses and evidence rewards.
- Session objective tracking and procedural low-frequency atmosphere tones.
- Runtime Persian HUD and touch controls.
- GitHub Actions workflow for Android APK builds.

## Build
Unity version: **6000.0.32f1**.

Open the project in Unity Hub, allow package import, then use **Ghost Hunt → Create Starter Scene** from the editor menu. Configure Android as the active platform and enable **ARCore** under Project Settings → XR Plug-in Management → Android. Connect an ARCore-supported Android phone for device testing.

For cloud builds, configure these GitHub Actions repository secrets under **Settings → Secrets and variables → Actions**:
- `UNITY_LICENSE` — required for a Unity Personal license (the contents of your activated `.ulf` file), or `UNITY_SERIAL` for a Professional license.
- `UNITY_EMAIL` — your Unity account email.
- `UNITY_PASSWORD` — your Unity account password.

Do not commit these values to the repository or paste them into chat. Then run the **Unity Android Build** workflow. A successful run publishes `GhostHunt.apk` as an artifact. The workflow checks for missing credentials before starting Unity and caches the Unity Library folder to speed up later builds.

## Important status
This is a playable foundation, not a finished commercial game. Real ghost art, animations, authored sound design, story chapters, localization polish, device QA, and ad-network integration remain production tasks. ARCore support depends on the target device and Unity's XR configuration.
