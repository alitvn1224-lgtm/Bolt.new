# Ghost Hunt — Android AR Horror

Unity 6 Android AR prototype. Persian-first UI, offline-first gameplay, ARCore camera/plane tracking, ghost encounters, tools, capture scoring, journal and local progression.

## Build
- Unity: 6000.0.32f1
- Android: ARM64, IL2CPP, min API 26
- Packages: AR Foundation 6.0.6, ARCore XR Plugin 6.0.6
- GitHub Actions: `.github/workflows/unity-android.yml`

## Cloud build
Add repository Actions secrets: `UNITY_LICENSE`, `UNITY_EMAIL`, `UNITY_PASSWORD`. Then run Actions → Unity Android Build → Run workflow. The APK is uploaded as a workflow artifact.

## First Unity editor setup
Open the project in Unity Hub. Use menu Ghost Hunt → Create Starter Scene. Enable ARCore in Project Settings → XR Plug-in Management → Android. Test on a supported ARCore Android device.

## Current scope
This repository contains the playable foundation and editor-generated starter scene. Production art, recorded spatial audio, store listing, ad network SDK, and device QA remain follow-up work. No APK is claimed until a cloud build succeeds.
