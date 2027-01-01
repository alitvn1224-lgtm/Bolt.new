#if UNITY_EDITOR
using UnityEditor;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;
using UnityEngine.InputSystem;
using UnityEngine.InputSystem.XR;
using UnityEngine.XR.ARFoundation;
using Unity.XR.CoreUtils;

namespace GhostHunt.Editor
{
    public static class GhostHuntSetup
    {
        [MenuItem("Ghost Hunt/Create Starter Scene")]
        public static void CreateScene() => CreateSceneForBuild();

        public static void CreateSceneForBuild()
        {
            EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);
            new GameObject("AR Session").AddComponent<ARSession>();
            var origin = new GameObject("XR Origin");
            var xr = origin.AddComponent<XROrigin>();
            var offset = new GameObject("Camera Offset");
            offset.transform.SetParent(origin.transform, false);
            var cameraGo = new GameObject("AR Camera");
            cameraGo.tag = "MainCamera";
            cameraGo.transform.SetParent(offset.transform, false);
            var cam = cameraGo.AddComponent<Camera>();
            cameraGo.AddComponent<ARCameraManager>();
            cameraGo.AddComponent<ARCameraBackground>();
            cam.clearFlags = CameraClearFlags.SolidColor;
            cam.backgroundColor = Color.black;
            cameraGo.AddComponent<AudioListener>();
            xr.Camera = cam;
            xr.CameraFloorOffsetObject = offset;
            xr.CameraYOffset = 0f;
            cam.nearClipPlane = 0.1f;

            var driver = cameraGo.AddComponent<TrackedPoseDriver>();
            driver.positionInput = new InputActionProperty(PoseAction("Position", "Vector3",
                "<XRHMD>/centerEyePosition", "<HandheldARInputDevice>/devicePosition"));
            driver.rotationInput = new InputActionProperty(PoseAction("Rotation", "Quaternion",
                "<XRHMD>/centerEyeRotation", "<HandheldARInputDevice>/deviceRotation"));

            var systems = new GameObject("Game Systems");
            systems.AddComponent<PlayerProgress>();
            systems.AddComponent<PhotoInventory>();
            systems.AddComponent<GameFlow>();
            systems.AddComponent<SessionObjectives>();
            systems.AddComponent<GroupSession>();
            systems.AddComponent<ShopSystem>();
            systems.AddComponent<ARCorePerformance>();
            systems.AddComponent<AtmosphereDirector>();
            var director = systems.AddComponent<EncounterDirector>();
            var huntCamera = systems.AddComponent<HuntCamera>();
            var tools = systems.AddComponent<PlayerToolController>();

            var prefabGo = GameObject.CreatePrimitive(PrimitiveType.Sphere);
            prefabGo.name = "GhostPrototype";
            prefabGo.transform.localScale = Vector3.one * 0.35f;
            prefabGo.AddComponent<GhostActor>();
            System.IO.Directory.CreateDirectory("Assets/GhostHunt");
            var shader = Shader.Find("Sprites/Default");
            if (shader == null) shader = Shader.Find("Standard");
            var mat = new Material(shader);
            mat.color = new Color(0.48f, 0.78f, 1f, 0.28f);
            AssetDatabase.CreateAsset(mat, "Assets/GhostHunt/GhostMaterial.mat");
            prefabGo.GetComponent<Renderer>().sharedMaterial = mat;
            PrefabUtility.SaveAsPrefabAsset(prefabGo, "Assets/GhostHunt/GhostPrototype.prefab");
            Object.DestroyImmediate(prefabGo);
            var prefabAsset = AssetDatabase.LoadAssetAtPath<GameObject>("Assets/GhostHunt/GhostPrototype.prefab");
            var prefab = prefabAsset.GetComponent<GhostActor>();

            Wire(director, "arCamera", cam);
            Wire(director, "ghostPrefab", prefab);
            Wire(huntCamera, "viewCamera", cam);
            Wire(tools, "viewCamera", cam);

            var canvasGo = new GameObject("HUD", typeof(Canvas), typeof(CanvasScaler), typeof(GraphicRaycaster));
            canvasGo.GetComponent<Canvas>().renderMode = RenderMode.ScreenSpaceOverlay;
            var scaler = canvasGo.GetComponent<CanvasScaler>();
            scaler.uiScaleMode = CanvasScaler.ScaleMode.ScaleWithScreenSize;
            scaler.referenceResolution = new Vector2(1080, 1920);
            scaler.matchWidthOrHeight = 0f;
            var menu = canvasGo.AddComponent<RuntimeMenu>();
            Wire(menu, "huntCamera", huntCamera);
            Wire(menu, "tools", tools);

            var boardGo = new GameObject("Spirit Board");
            var board = boardGo.AddComponent<SpiritBoard>();
            Wire(menu, "board", board);

            new GameObject("EventSystem", typeof(EventSystem));
            System.IO.Directory.CreateDirectory("Assets/GhostHunt/Scenes");
            EditorSceneManager.SaveScene(EditorSceneManager.GetActiveScene(), "Assets/GhostHunt/Scenes/GhostHunt.unity");
            AssetDatabase.SaveAssets();
            AssetDatabase.Refresh();
            Debug.Log("Ghost Hunt starter scene created with AR tracking, 3 modes, inventory, shop, and group session.");
        }

        static InputAction PoseAction(string name, string type, params string[] bindings)
        {
            var action = new InputAction(name, InputActionType.Value, expectedControlType: type);
            foreach (var binding in bindings) action.AddBinding(binding);
            return action;
        }

        static void Wire(Object target, string property, Object value)
        {
            var so = new SerializedObject(target);
            var p = so.FindProperty(property);
            if (p != null) { p.objectReferenceValue = value; so.ApplyModifiedProperties(); }
        }
    }
}
#endif