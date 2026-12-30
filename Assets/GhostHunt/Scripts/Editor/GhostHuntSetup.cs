#if UNITY_EDITOR
using UnityEditor;
using UnityEditor.SceneManagement;
using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;
using Unity.XR.CoreUtils;
using UnityEngine.XR.ARFoundation;

namespace GhostHunt.Editor
{
    public static class GhostHuntSetup
    {
        [MenuItem("Ghost Hunt/Create Starter Scene")]
        public static void CreateScene()
        {
            var scene = EditorSceneManager.NewScene(NewSceneSetup.EmptyScene, NewSceneMode.Single);
            var session = new GameObject("AR Session"); session.AddComponent<ARSession>();
            var origin = new GameObject("XR Origin"); var xr = origin.AddComponent<XROrigin>();
            var cameraGo = new GameObject("AR Camera"); cameraGo.tag = "MainCamera";
            cameraGo.transform.SetParent(origin.transform, false);
            var cam = cameraGo.AddComponent<Camera>(); cameraGo.AddComponent<AudioListener>();
            xr.Camera = cam; xr.CameraFloorOffsetObject = cameraGo;
            origin.AddComponent<ARPlaneManager>(); origin.AddComponent<ARRaycastManager>();

            var systems = new GameObject("Game Systems");
            systems.AddComponent<PlayerProgress>();
            var director = systems.AddComponent<EncounterDirector>();
            var prefab = GameObject.CreatePrimitive(PrimitiveType.Sphere);
            prefab.name = "GhostPrototype";
            prefab.transform.localScale = Vector3.one * .35f;
            var col = prefab.GetComponent<Collider>(); col.isTrigger = false;
            prefab.AddComponent<GhostActor>();
            var renderer = prefab.GetComponent<Renderer>();
            renderer.sharedMaterial = new Material(Shader.Find("Universal Render Pipeline/Lit"));
            PrefabUtility.SaveAsPrefabAsset(prefab, "Assets/GhostHunt/GhostPrototype.prefab");
            Object.DestroyImmediate(prefab);
            var so = new SerializedObject(director); so.FindProperty("arCamera").objectReferenceValue = cam;
            so.FindProperty("ghostPrefab").objectReferenceValue = AssetDatabase.LoadAssetAtPath<GhostActor>("Assets/GhostHunt/GhostPrototype.prefab"); so.ApplyModifiedProperties();

            var canvasGo = new GameObject("HUD", typeof(Canvas), typeof(CanvasScaler), typeof(GraphicRaycaster));
            var canvas = canvasGo.GetComponent<Canvas>(); canvas.renderMode = RenderMode.ScreenSpaceOverlay;
            var textGo = new GameObject("Status", typeof(RectTransform), typeof(Text)); textGo.transform.SetParent(canvasGo.transform, false);
            var t = textGo.GetComponent<Text>(); t.font = Resources.GetBuiltinResource<Font>("Arial.ttf"); t.fontSize = 26; t.alignment = TextAnchor.UpperCenter; t.color = Color.white; t.text = "شکار ارواح";
            var rt = t.rectTransform; rt.anchorMin = new Vector2(.05f,.75f); rt.anchorMax = new Vector2(.95f,.98f); rt.offsetMin = rt.offsetMax = Vector2.zero;
            var menu = canvasGo.AddComponent<RuntimeMenu>(); var mso = new SerializedObject(menu); mso.FindProperty("status").objectReferenceValue = t; mso.ApplyModifiedProperties();
            new GameObject("EventSystem", typeof(EventSystem), typeof(StandaloneInputModule));
            EditorSceneManager.SaveScene(scene, "Assets/GhostHunt/Scenes/GhostHunt.unity");
            AssetDatabase.SaveAssets(); AssetDatabase.Refresh();
            EditorUtility.DisplayDialog("Ghost Hunt", "Starter AR scene created. Enable ARCore in XR Plug-in Management before building.", "OK");
        }
    }
}
#endif
