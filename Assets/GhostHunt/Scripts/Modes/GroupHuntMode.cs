using UnityEngine;
namespace GhostHunt
{
    public sealed class GroupHuntMode : MonoBehaviour
    {
        public void Enter()
        {
            GroupSession.Instance?.BeginSetup(4);
            GameFlow.Instance?.SetMode(GameMode.GroupHunt);
        }
        public void SetPlayerCount(int count) { GroupSession.Instance?.BeginSetup(count); }
        public bool AddPlayerName(string name) { return GroupSession.Instance != null && GroupSession.Instance.RegisterName(name); }
        public bool LockBoard()
        {
            if (GroupSession.Instance == null || !GroupSession.Instance.LockBoard()) return false;
            EncounterDirector.Instance?.NotifyBoardLocked();
            return true;
        }
        public string FinishSession()
        {
            var session = GroupSession.Instance;
            string result = session == null ? "جلسه تمام شد." :
                $"جلسه گروهی تمام شد. امتیاز {session.SessionScore} | عکس‌ها {session.SessionCaptures}";
            session?.EndAndSave();
            GameFlow.Instance?.SetMode(GameMode.None);
            return result;
        }
    }
}