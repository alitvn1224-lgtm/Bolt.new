#if UNITY_EDITOR
using System.IO;
using UnityEditor;
using UnityEditor.Build.Reporting;
using UnityEditor.XR.Management;
using UnityEditor.XR.Management.Metadata;
using UnityEngine;
using UnityEngine.Rendering;
using UnityEngine.XR.ARCore;
using UnityEngine.XR.Management;

namespace GhostHunt.Editor
{
    public static class GhostHuntBuild
    {
        public static void PerformBuild()
        {
            EditorUserBuildSettings.SwitchActiveBuildTarget(BuildTargetGroup.Android, BuildTarget.Android);
            PlayerSettings.productName = "Ghost Hunt";
            PlayerSettings.companyName = "Ghost Hunt Studio";
            PlayerSettings.applicationIdentifier = "com.alitvn.ghosthunt";
            PlayerSettings.bundleVersion = "0.3.0";
            PlayerSettings.Android.bundleVersionCode = 3;
            PlayerSettings.defaultInterfaceOrientation = UIOrientation.Portrait;
            UseNewInputSystem();
            PlayerSettings.Android.minSdkVersion = AndroidSdkVersions.AndroidApiLevel26;
            PlayerSettings.Android.targetArchitectures = AndroidArchitecture.ARM64;
            PlayerSettings.SetScriptingBackend(BuildTargetGroup.Android, ScriptingImplementation.IL2CPP);
            PlayerSettings.SetManagedStrippingLevel(BuildTargetGroup.Android, ManagedStrippingLevel.Medium);
            PlayerSettings.SetUseDefaultGraphicsAPIs(BuildTarget.Android, false);
            PlayerSettings.SetGraphicsAPIs(BuildTarget.Android, new[] { GraphicsDeviceType.OpenGLES3 });

            ConfigureARCore();
            GhostHuntSetup.CreateSceneForBuild();

            Directory.CreateDirectory("build");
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

        // AR camera tracking needs the Input System backend (0 = old, 1 = new, 2 = both;
        // "both" is not supported on Android).
        static void UseNewInputSystem()
        {
            var assets = AssetDatabase.LoadAllAssetsAtPath("ProjectSettings/ProjectSettings.asset");
            if (assets.Length == 0) return;
            var settings = new SerializedObject(assets[0]);
            var handler = settings.FindProperty("activeInputHandler");
            if (handler == null) return;
            handler.intValue = 1;
            settings.ApplyModifiedPropertiesWithoutUndo();
            AssetDatabase.SaveAssets();
        }

        static void ConfigureARCore()
        {
            const string settingsPath = "Assets/XR/Settings/XRGeneralSettingsPerBuildTarget.asset";
            Directory.CreateDirectory("Assets/XR/Settings");

            XRGeneralSettingsPerBuildTarget buildTargets = null;
            EditorBuildSettings.TryGetConfigObject(XRGeneralSettings.k_SettingsKey, out buildTargets);
            if (buildTargets == null)
            {
                buildTargets = AssetDatabase.LoadAssetAtPath<XRGeneralSettingsPerBuildTarget>(settingsPath);
                if (buildTargets == null)
                {
                    buildTargets = ScriptableObject.CreateInstance<XRGeneralSettingsPerBuildTarget>();
                    AssetDatabase.CreateAsset(buildTargets, settingsPath);
                }
                EditorBuildSettings.AddConfigObject(XRGeneralSettings.k_SettingsKey, buildTargets, true);
            }

            if (!buildTargets.HasSettingsForBuildTarget(BuildTargetGroup.Android))
                buildTargets.CreateDefaultSettingsForBuildTarget(BuildTargetGroup.Android);
            if (!buildTargets.HasManagerSettingsForBuildTarget(BuildTargetGroup.Android))
                buildTargets.CreateDefaultManagerSettingsForBuildTarget(BuildTargetGroup.Android);

            var settings = buildTargets.SettingsForBuildTarget(BuildTargetGroup.Android);
            settings.InitManagerOnStart = true;
            var manager = settings.Manager;
            bool arCoreAlreadyAssigned = false;
            foreach (var loader in manager.activeLoaders)
                if (loader is ARCoreLoader) arCoreAlreadyAssigned = true;

            if (!arCoreAlreadyAssigned &&
                !XRPackageMetadataStore.AssignLoader(manager, typeof(ARCoreLoader).FullName, BuildTargetGroup.Android))
                throw new System.Exception("Could not enable the ARCore XR loader for Android.");

            EditorUtility.SetDirty(settings);
            EditorUtility.SetDirty(manager);
            EditorUtility.SetDirty(buildTargets);
            AssetDatabase.SaveAssets();
        }
    }
}
#endif