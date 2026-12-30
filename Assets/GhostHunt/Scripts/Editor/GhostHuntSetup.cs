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
            cameraGo.AddComponent<AudioListener>();
            xr.Camera = cam;
            xr.CameraFloorOffsetObject = origin;
            origin.AddComponent<ARPlaneManager>();
            origin.AddComponent<ARRaycastManager>();

            var systems = new GameObject("Game Systems");
            systems.AddComponent<PlayerProgress>();
            var director = systems.AddComponent<EncounterDirector>();
            var prefabGo = GameObject.CreatePrimitive(PrimitiveType.Sphere);
            prefabGo.name = "GhostPrototype";
            prefabGo.transform.localScale = Vector3.one * .35f;
            prefabGo.AddComponent<GhostActor>();
            var mat = new Material(Shader.Find("Universal Render Pipeline/Lit"));
            if (mat.shader == null) mat = new Material(Shader.Find("Standard"));
            prefabGo.GetComponent<Renderer>().sharedMaterial = mat;
            PrefabUtility.SaveAsPrefabAsset(prefabGo, "Assets/GhostHunt/GhostPrototype.prefab");
            Object.DestroyImmediate(prefabGo);
            var prefab = AssetDatabase.LoadAssetAtPath<GameObject>("Assets/GhostHunt/GhostPrototype.prefab").GetComponent<GhostActor>();
            var so = new SerializedObject(director);
            so.FindProperty("arCamera").objectReferenceValue = cam;
            so.FindProperty("ghostPrefab").objectReferenceValue = prefab;
            so.ApplyModifiedProperties();

            var canvasGo = new GameObject("HUD", typeof(Canvas), typeof(CanvasScaler), typeof(GraphicRaycaster));
            canvasGo.GetComponent<Canvas>().renderMode = RenderMode.ScreenSpaceOverlay;
            var textGo = new GameObject("Status", typeof(RectTransform), typeof(Text));
            textGo.transform.SetParent(canvasGo.transform, false);
            var t = textGo.GetComponent<Text>();
            t.font = Resources.GetBuiltinResource<Font>("Arial.ttf");
            t.fontSize = 26; t.alignment = TextAnchor.UpperCenter; t.color = Color.white;
            t.text = "شکار ارواح";
            var rt = t.rectTransform;
            rt.anchorMin = new Vector2(.05f,.75f); rt.anchorMax = new Vector2(.95f,.98f);
            rt.offsetMin = rt.offsetMax = Vector2.zero;
            var menu = canvasGo.AddComponent<RuntimeMenu>();
            var mso = new SerializedObject(menu);
            mso.FindProperty("status").objectReferenceValue = t;
            mso.ApplyModifiedProperties();
            new GameObject("EventSystem", typeof(EventSystem), typeof(StandaloneInputModule));
            EditorSceneManager.SaveScene(EditorSceneManager.GetActiveScene(), "Assets/GhostHunt/Scenes/GhostHunt.unity");
            AssetDatabase.SaveAssets();
            AssetDatabase.Refresh();
        }
    }
}
#endif
