#if UNITY_EDITOR
using UnityEditor;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;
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
            var cameraGo = new GameObject("AR Camera");
            cameraGo.tag = "MainCamera";
            cameraGo.transform.SetParent(origin.transform, false);
            var cam = cameraGo.AddComponent<Camera>();
            cameraGo.AddComponent<ARCameraManager>();
            cameraGo.AddComponent<ARCameraBackground>();
            cam.clearFlags = CameraClearFlags.SolidColor;
            cam.backgroundColor = Color.black;
            cameraGo.AddComponent<AudioListener>();
            xr.Camera = cam;
            xr.CameraFloorOffsetObject = origin;
            origin.AddComponent<ARPlaneManager>();
            origin.AddComponent<ARRaycastManager>();

            var systems = new GameObject("Game Systems");
            systems.AddComponent<PlayerProgress>();
            systems.AddComponent<SessionObjectives>();
            systems.AddComponent<AtmosphereDirector>();
            var director = systems.AddComponent<EncounterDirector>();
            var huntCamera = systems.AddComponent<HuntCamera>();
            var tools = systems.AddComponent<PlayerToolController>();

            var prefabGo = GameObject.CreatePrimitive(PrimitiveType.Sphere);
            prefabGo.name = "GhostPrototype";
            prefabGo.transform.localScale = Vector3.one * .35f;
            prefabGo.AddComponent<GhostActor>();
            var shader = Shader.Find("Universal Render Pipeline/Lit");
            if (shader == null) shader = Shader.Find("Standard");
            if (shader != null)
            {
                var mat = new Material(shader);
                mat.color = new Color(.48f,.78f,1f,.72f);
                prefabGo.GetComponent<Renderer>().sharedMaterial = mat;
            }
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
            scaler.matchWidthOrHeight = .5f;
            var textGo = new GameObject("Status", typeof(RectTransform), typeof(Text));
            textGo.transform.SetParent(canvasGo.transform, false);
            var t = textGo.GetComponent<Text>();
            t.font = Resources.GetBuiltinResource<Font>("Arial.ttf");
            t.fontSize = 26; t.alignment = TextAnchor.UpperCenter; t.color = Color.white;
            t.text = "شکار ارواح";
            var rt = t.rectTransform;
            rt.anchorMin = new Vector2(.04f,.78f); rt.anchorMax = new Vector2(.96f,.98f);
            rt.offsetMin = rt.offsetMax = Vector2.zero;
            var menu = canvasGo.AddComponent<RuntimeMenu>();
            Wire(menu, "status", t);
            Wire(menu, "huntCamera", huntCamera);
            Wire(menu, "tools", tools);
            var boardGo = new GameObject("Spirit Board");
            var board = boardGo.AddComponent<SpiritBoard>();
            Wire(menu, "board", board);

            new GameObject("EventSystem", typeof(EventSystem), typeof(StandaloneInputModule));
            System.IO.Directory.CreateDirectory("Assets/GhostHunt/Scenes");
            EditorSceneManager.SaveScene(EditorSceneManager.GetActiveScene(), "Assets/GhostHunt/Scenes/GhostHunt.unity");
            AssetDatabase.SaveAssets();
            AssetDatabase.Refresh();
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