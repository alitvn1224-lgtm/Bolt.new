using UnityEngine;
using UnityEngine.UI;

namespace GhostHunt
{
    public sealed class RuntimeMenu : MonoBehaviour
    {
        [SerializeField] Text status;
        [SerializeField] HuntCamera huntCamera;
        [SerializeField] PlayerToolController tools;
        void Start() { Refresh(); }
        public void Refresh()
        {
            if (!status) return;
            var d = PlayerProgress.Instance ? PlayerProgress.Instance.Data : new SaveData();
            status.text = $"شکار ارواح\nسطح {d.level}  |  سکه {d.coins}\nابزار: {d.equippedTool}\nبرای شکار، روح را در مرکز تصویر بگیر.";
        }
        public void Capture() { huntCamera?.Capture(); Refresh(); }
        public void UseTool() { tools?.UseEquippedTool(); Refresh(); }
        public void AddPracticeXp() { PlayerProgress.Instance?.AddXp(10); Refresh(); }
    }
}
