using UnityEngine;
namespace GhostHunt
{
    public sealed class CareerMode : MonoBehaviour
    {
        public void Enter() { GameFlow.Instance?.SetMode(GameMode.Career); }
        public string StatusText()
        {
            if (PlayerProgress.Instance == null) return "کریر";
            var d = PlayerProgress.Instance.Data;
            return $"کریر — مأموریت {d.careerMissionIndex + 1} | امتیاز کریر {d.careerScore}";
        }
    }
}