using UnityEngine;
using UnityEngine.UI;

namespace GhostHunt
{
    public sealed class SpiritBoard : MonoBehaviour
    {
        [SerializeField] Text response;
        readonly string[] lines = { "پشت سرت را نگاه نکن...", "من هنوز اینجا هستم.", "اسم مرا به یاد بیاور.", "چراغ را خاموش کن.", "در را باز نگذار." };
        public void Summon()
        {
            bool failed = Random.value < .22f;
            if (response) response.text = failed ? "ارتباط قطع شد..." : lines[Random.Range(0, lines.Length)];
            if (failed) PlayerProgress.Instance?.FailSummon();
            else PlayerProgress.Instance?.AddXp(8);
        }
    }
}
