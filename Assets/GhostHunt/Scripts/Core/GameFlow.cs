using System;
using UnityEngine;
namespace GhostHunt
{
    public sealed class GameFlow : MonoBehaviour
    {
        public static GameFlow Instance { get; private set; }
        public GameMode CurrentMode { get; private set; } = GameMode.None;
        public event Action<GameMode> ModeChanged;
        void Awake()
        {
            if (Instance != null && Instance != this) { Destroy(gameObject); return; }
            Instance = this;
            DontDestroyOnLoad(gameObject);
        }
        public void SetMode(GameMode mode)
        {
            CurrentMode = mode;
            ModeChanged?.Invoke(mode);
            if (EncounterDirector.Instance != null) EncounterDirector.Instance.OnModeChanged(mode);
            if (SessionObjectives.Instance != null) SessionObjectives.Instance.OnModeChanged(mode);
        }
        public string ModeLabel()
        {
            switch (CurrentMode)
            {
                case GameMode.FreeHunt: return "شکار آزاد";
                case GameMode.GroupHunt: return "شکار گروهی";
                case GameMode.Career: return "کریر";
                default: return "منو";
            }
        }
    }
}