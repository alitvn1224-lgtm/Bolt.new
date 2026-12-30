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
        }
    }
}
#endif
