using UnityEngine;
using UnityEngine.UI;

namespace GhostHunt
{
    public sealed class HuntJournal : MonoBehaviour
    {
        [SerializeField] Text output;
        void OnEnable() { Refresh(); }
        public void Refresh()
        {
            if (!output) return;
            var d = PlayerProgress.Instance ? PlayerProgress.Instance.Data : new SaveData();
            output.text = $"پرونده شکار\nسطح: {d.level}\nتجربه: {d.xp}\nسکه: {d.coins}\nارواح ثبت‌شده: {d.captures}\nاحضار ناموفق: {d.failedSummons}\nابزار فعال: {d.equippedTool}";
        }
    }
}