using UnityEngine;
namespace GhostHunt
{
    /// <summary>Frame rate and screen settings for AR on phones.</summary>
    public sealed class ARCorePerformance : MonoBehaviour
    {
        [SerializeField] int targetFrameRate = 30;
        void Start()
        {
            QualitySettings.vSyncCount = 0;
            Application.targetFrameRate = targetFrameRate;
            Screen.sleepTimeout = SleepTimeout.NeverSleep;
        }
    }
}