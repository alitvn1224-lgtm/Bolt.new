using UnityEngine;
namespace GhostHunt
{
    public sealed class SpiritBoard : MonoBehaviour
    {
        const float Cooldown=20f;float readyAt;
        readonly string[] lines={"پشت سرت را نگاه نکن...","من هنوز اینجا هستم.","اسم مرا به یاد بیاور.","چراغ را خاموش کن.","در را باز نگذار.","صدای قدم‌ها را می‌شنوی؟","این خانه تنها نیست.","به نور نزدیک نشو...","یکی از شما دروغ می‌گوید.","کنار میز ایستاده‌ام."};
        public string Summon()
        {
            if(Time.time<readyAt)return $"تخته ساکت است. {Mathf.CeilToInt(readyAt-Time.time)} ثانیه صبر کن.";
            readyAt=Time.time+Cooldown;
            if(Random.value<0.2f){PlayerProgress.Instance?.FailSummon();return "ارتباط قطع شد... چیزی پاسخ نداد.";}
            PlayerProgress.Instance?.AddEvidence();SessionObjectives.Instance?.Evidence();
            if(GameFlow.Instance!=null&&GameFlow.Instance.CurrentMode==GameMode.GroupHunt)GroupSession.Instance?.AddBoardEvidence(10);
            string line=lines[Random.Range(0,lines.Length)];var session=GroupSession.Instance;
            if(GameFlow.Instance!=null&&GameFlow.Instance.CurrentMode==GameMode.GroupHunt&&session!=null&&session.Members.Count>0)
                line=session.Members[Random.Range(0,session.Members.Count)].name+"... "+line;
            return line;
        }
    }
}