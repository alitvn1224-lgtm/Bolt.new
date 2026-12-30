#if UNITY_EDITOR
using UnityEditor;
using UnityEditor.Build.Reporting;
using UnityEngine;

namespace GhostHunt.Editor
{
    public static class GhostHuntBuild
    {
        public static void PerformBuild()
        {
            EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android);
            PlayerSettings.productName = "Ghost Hunt";
            PlayerSettings.companyName = "Ghost Hunt Studio";
            PlayerSettings.applicationIdentifier = "com.ghosthunt.mobile";
            PlayerSettings.bundleVersion = "0.1.0";
            PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel26;
            PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64;
            PlayerSettings.SetScriptingBackend(BuildTargetGroup.Android, ScriptingImplementation.IL2CPP);
            PlayerSettings.SetManagedStrippingLevel(BuildTargetGroup.Android, ManagedStrippingLevel.Medium);
            GhostHuntSetup.CreateSceneForBuild();
            var options = new BuildPlayerOptions
            {
                scenes = new[] { "Assets/GhostHunt/Scenes/GhostHunt.unity" },
                locationPathName = "build/GhostHunt.apk",
                target = BuildTarget.Android,
                options = BuildOptions.None
            };
            var report = BuildPipeline.BuildPlayer(options);
            if (report.summary.result != BuildResult.Succeeded)
                throw new System.Exception("Android build failed: " + report.summary.result);
            Debug.Log("Ghost Hunt APK built: " + report.summary.totalSize + " bytes");
        }
    }
}
#endif