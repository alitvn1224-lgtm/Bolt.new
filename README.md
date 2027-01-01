# Ghost Hunt — Android AR Horror (v0.3)

A Persian-first, offline-friendly AR ghost-hunting prototype built with Unity 6 and AR Foundation.

## Included systems
- AR Foundation / ARCore phone tracking and generated starter scene.
- Three modes: Free Hunt, Career, and local Group Hunt (2–6 players).
- Timed ghost encounters with common and rare ghost types.
- Flashlight reveal, EMF direction/distance, salt delay, and Spirit Box identification.
- Camera capture with quality scoring, XP, coins, local photo inventory, and photo sales.
- Upgrade shop for tools and camera quality.
- Spirit board evidence, career objectives, and local save data.
- Persian shaping / right-to-left UI helpers and safe-area handling.
- GitHub Actions workflow for Android APK builds.

## Unity project
Unity Editor: **6000.0.32f1**  
Android package ID: **com.alitvn.ghosthunt**  
Minimum Android API: **26**  
Architecture: **ARM64**

The build method `GhostHunt.Editor.GhostHuntBuild.PerformBuild` generates the starter AR scene, configures the Android ARCore loader, and builds `build/GhostHunt.apk`.

## Build credentials
The GitHub Actions workflow requires repository Actions secrets:
- `UNITY_LICENSE`: activated Unity Personal license file contents (ULF), or `UNITY_SERIAL` for a Professional license.
- `UNITY_EMAIL`: Unity account email.
- `UNITY_PASSWORD`: Unity account password.

Never commit credentials or paste them into chat. Email/password alone do not replace the Unity license/serial requirement. A successful workflow uploads `GhostHunt.apk` as the `GhostHunt-Android-APK` artifact.

## Status and limitations
This is a playable prototype foundation, not a finished commercial game. The repository has not yet been compiled by the Unity Editor in this environment. Device testing on an ARCore-supported Android phone is still required. The v0.3 ZIP also includes a DejaVu-based Persian font asset; the text helper currently falls back to Unity's built-in runtime font if that binary font is not present in the repository.
