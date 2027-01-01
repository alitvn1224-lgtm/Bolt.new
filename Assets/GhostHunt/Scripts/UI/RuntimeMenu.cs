using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;

namespace GhostHunt
{
    public sealed class RuntimeMenu : MonoBehaviour
    {
        [SerializeField] Text status;
        [SerializeField] HuntCamera huntCamera;
        [SerializeField] PlayerToolController tools;
        [SerializeField] SpiritBoard board;
        Text feedback;
        void Start()
        {
            if (!huntCamera) huntCamera = FindFirstObjectByType<HuntCamera>();
            if (!tools) tools = FindFirstObjectByType<PlayerToolController>();
            if (!board) board = FindFirstObjectByType<SpiritBoard>();
            BuildControls();
            Refresh();
        }
        void BuildControls()
        {
            var panel = new GameObject("Controls", typeof(RectTransform), typeof(Image));
            panel.transform.SetParent(transform, false);
            var image = panel.GetComponent<Image>(); image.color = new Color(0,0,0,.62f);
            var pr = panel.GetComponent<RectTransform>();
            pr.anchorMin = new Vector2(.04f,.025f); pr.anchorMax = new Vector2(.96f,.23f);
            pr.offsetMin = pr.offsetMax = Vector2.zero;
            var grid = panel.AddComponent<GridLayoutGroup>();
            grid.cellSize = new Vector2(150, 62); grid.spacing = new Vector2(8, 8);
            grid.padding = new RectOffset(10,10,10,10);
            grid.constraint = GridLayoutGroup.Constraint.FixedColumnCount; grid.constraintCount = 3;
            AddButton(panel.transform, "ثبت روح", Capture);
            AddButton(panel.transform, "استفاده از ابزار", UseTool);
            AddButton(panel.transform, "تخته احضار", Summon);
            AddButton(panel.transform, "چراغ قوه", () => Equip("Flashlight"));
            AddButton(panel.transform, "EMF", () => Equip("EMF"));
            AddButton(panel.transform, "نمک", () => Equip("Salt"));
            AddButton(panel.transform, "جعبه روح", () => Equip("SpiritBox"));
            feedback = CreateText(transform, "Feedback", 18, TextAnchor.MiddleCenter);
            var fr = feedback.rectTransform;
            fr.anchorMin = new Vector2(.05f,.25f); fr.anchorMax = new Vector2(.95f,.34f);
            fr.offsetMin = fr.offsetMax = Vector2.zero;
        }
        void AddButton(Transform parent, string label, UnityEngine.Events.UnityAction action)
        {
            var go = new GameObject(label, typeof(RectTransform), typeof(Image), typeof(Button));
            go.transform.SetParent(parent, false);
            go.GetComponent<Image>().color = new Color(.16f,.19f,.24f,.96f);
            go.GetComponent<Button>().onClick.AddListener(action);
            var text = CreateText(go.transform, "Label", 17, TextAnchor.MiddleCenter);
            text.text = label;
            text.rectTransform.anchorMin = Vector2.zero; text.rectTransform.anchorMax = Vector2.one;
            text.rectTransform.offsetMin = text.rectTransform.offsetMax = Vector2.zero;
        }
        Text CreateText(Transform parent, string name, int size, TextAnchor align)
        {
            var go = new GameObject(name, typeof(RectTransform), typeof(Text));
            go.transform.SetParent(parent, false);
            var t = go.GetComponent<Text>(); t.font = Resources.GetBuiltinResource<Font>("Arial.ttf");
            t.fontSize = size; t.alignment = align; t.color = Color.white; t.horizontalOverflow = HorizontalWrapMode.Wrap;
            return t;
        }
        public void Refresh()
        {
            if (!status) return;
            var d = PlayerProgress.Instance ? PlayerProgress.Instance.Data : new SaveData();
            status.text = $"شکار ارواح\nسطح {d.level}  |  تجربه {d.xp}  |  سکه {d.coins}\nابزار: {d.equippedTool}  |  شکارها: {d.captures}";
        }
        void Say(string s) { if (feedback) feedback.text = s; Refresh(); }
        public void Capture() { bool ok = huntCamera && huntCamera.Capture(); Say(ok ? "روح در پرونده ثبت شد." : "روحی در مرکز تصویر نیست یا هنوز آماده ثبت نیست."); }
        public void UseTool() { bool ok = tools && tools.UseEquippedTool(); Say(ok ? "ابزار اثر گذاشت..." : "فعلاً پاسخی از ابزار دریافت نشد."); }
        public void Summon() { board?.Summon(); Say("صدای ضعیفی از اطراف شنیده می‌شود..."); }
        void Equip(string tool) { PlayerProgress.Instance?.Equip(tool); Say("ابزار انتخاب شد: " + tool); }
    }
}