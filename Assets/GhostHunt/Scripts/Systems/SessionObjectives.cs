using UnityEngine;

namespace GhostHunt
{
    public sealed class SessionObjectives : MonoBehaviour
    {
        public static SessionObjectives Instance { get; private set; }
        public int CapturesThisSession { get; private set; }
        public int EvidenceActions { get; private set; }
        public string CurrentObjective { get; private set; } = "اولین روح را پیدا کن";
        void Awake() { Instance = this; }
        void OnEnable()
        {
            EncounterDirector.GhostAppeared += OnAppeared;
            EncounterDirector.GhostEscaped += OnEscaped;
        }
        void OnDisable()
        {
            EncounterDirector.GhostAppeared -= OnAppeared;
            EncounterDirector.GhostEscaped -= OnEscaped;
        }
        void OnAppeared(GhostActor ghost) { CurrentObjective = "روح را در مرکز تصویر نگه دار و ثبت کن"; }
        void OnEscaped(GhostActor ghost) { CurrentObjective = "رد روح را پیدا کن؛ دوباره ظاهر می‌شود"; }
        public void Captured()
        {
            CapturesThisSession++;
            CurrentObjective = CapturesThisSession < 3 ? "روح بعدی را پیدا کن" : "سه روح ثبت شد؛ شکار موفق!";
        }
        public void Evidence() { EvidenceActions++; }
    }
}