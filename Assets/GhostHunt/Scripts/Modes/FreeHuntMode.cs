using UnityEngine;
namespace GhostHunt
{
    public sealed class FreeHuntMode : MonoBehaviour
    {
        public void Enter() { GameFlow.Instance?.SetMode(GameMode.FreeHunt); }
    }
}