using UnityEngine;
using UnityEngine.UI;

namespace GhostHunt
{
    public sealed class SpiritBoard : MonoBehaviour
    {
        [SerializeField] Text response;
        readonly string[] lines = {
            "پشت سرت را نگاه نکن...",
            "من هنوز اینجا هستم.",
            "اسم مرا به یاد بیاور.",
            "چراغ را خاموش کن.",
            "در را باز نگذار.",
            "صدای قدم‌ها را می‌شنوی؟",
            "این خانه تنها نیست.",
            "به نور نزدیک نشو..."
        };
        public void Summon()
        {
            bool failed = Random.value < .2f;
            if (response)
                response.text = failed ? "ارتباط قطع شد... چیزی پاسخ نداد." : lines[Random.Range(0, lines.Length)];
            if (failed) PlayerProgress.Instance?.FailSummon();
            else PlayerProgress.Instance?.AddEvidence();
        }
    }
}