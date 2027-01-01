using System;
using UnityEngine;
namespace GhostHunt
{
    public sealed class SessionObjectives : MonoBehaviour
    {
        public static SessionObjectives Instance { get; private set; }
        const float HighQuality=0.75f;const int MissionCoins=60;
        int capturesThisSession,missionProgress;
        public string CurrentObjective { get; private set; }="حالت بازی را انتخاب کن";
        public event Action Changed;
        public bool NeedsRare=>InMode(GameMode.Career)&&MissionType==1;
        int MissionIndex=>PlayerProgress.Instance!=null?PlayerProgress.Instance.Data.careerMissionIndex:0;
        int MissionType=>MissionIndex%4;
        void Awake(){Instance=this;}
        void OnEnable(){EncounterDirector.GhostAppeared+=OnAppeared;EncounterDirector.GhostEscaped+=OnEscaped;}
        void OnDisable(){EncounterDirector.GhostAppeared-=OnAppeared;EncounterDirector.GhostEscaped-=OnEscaped;}
        static bool InMode(GameMode mode)=>GameFlow.Instance!=null&&GameFlow.Instance.CurrentMode==mode;
        void Set(string text){CurrentObjective=text;Changed?.Invoke();}
        public void OnModeChanged(GameMode mode)
        {
            capturesThisSession=0;missionProgress=0;
            switch(mode){case GameMode.FreeHunt:Set("در فضا بگرد و از ارواح عکس بگیر");break;
            case GameMode.GroupHunt:Set("نفرات را ثبت کن، بعد تخته را قفل کن");break;
            case GameMode.Career:Set(MissionText());break;default:Set("حالت بازی را انتخاب کن");break;}
        }
        int MissionTarget()=>MissionType==0?2:MissionType==1?1:3;
        string MissionText()
        {
            string goal=MissionType==0?"۲ روح ثبت کن":MissionType==1?"از یک روح نادر عکس بگیر":MissionType==2?"۳ مدرک از تخته بگیر":"۳ عکس با کیفیت حداقل ۷۵٪ بگیر";
            return $"مأموریت: {goal} ({missionProgress}/{MissionTarget()})";
        }
        void Advance()
        {
            missionProgress++;if(missionProgress<MissionTarget()){Set(MissionText());return;}
            missionProgress=0;PlayerProgress.Instance?.AdvanceCareerMission();PlayerProgress.Instance?.AddCoins(MissionCoins);
            Set($"مأموریت انجام شد (+{MissionCoins} سکه)\n"+MissionText());
        }
        void OnAppeared(GhostActor ghost)
        {
            if(InMode(GameMode.Career))return;
            Set(InMode(GameMode.GroupHunt)?"روح کنار میز ظاهر شد، سریع عکس بگیر!":"روح را در مرکز تصویر نگه دار و ثبت کن");
        }
        void OnEscaped(GhostActor ghost){if(!InMode(GameMode.Career))Set("روح فرار کرد؛ رد بعدی را پیدا کن");}
        public void Captured(float quality,bool rare)
        {
            capturesThisSession++;
            if(InMode(GameMode.Career))
            {
                bool counts=MissionType==0||(MissionType==1&&rare)||(MissionType==3&&quality>=HighQuality);
                if(counts)Advance();
            }
            else if(InMode(GameMode.FreeHunt))Set(capturesThisSession<3?"عکس بعدی را بگیر":"شکار خوب پیش می‌رود؛ به فروشگاه سر بزن");
            else if(InMode(GameMode.GroupHunt))Set("امتیاز گروهی ثبت شد");
        }
        public void Evidence(){if(InMode(GameMode.Career)&&MissionType==2)Advance();}
    }
}