using UnityEngine;

namespace GhostHunt
{
    public sealed class ShopSystem : MonoBehaviour
    {
        public static ShopSystem Instance { get; private set; }

        public static readonly string[] UpgradeTools =
        {
            "Flashlight", "EMF", "Salt", "SpiritBox", "Camera"
        };

        public static readonly string[] UpgradeLabelsFa =
        {
            "چراغ‌قوه", "EMF", "نمک", "جعبه روح", "دوربین"
        };

        void Awake()
        {
            if (Instance != null && Instance != this) { Destroy(gameObject); return; }
            Instance = this;
        }

        public bool TryUpgrade(string tool)
        {
            return PlayerProgress.Instance != null && PlayerProgress.Instance.UpgradeTool(tool);
        }

        public string UpgradeLine(int index)
        {
            if (index < 0 || index >= UpgradeTools.Length) return "";
            string tool = UpgradeTools[index];
            int level = PlayerProgress.Instance != null ? PlayerProgress.Instance.GetToolLevel(tool) : 0;
            int cost = PlayerProgress.UpgradeCost(level);
            return $"{UpgradeLabelsFa[index]} L{level} — هزینه {cost}";
        }

        public int SellAllPhotos()
        {
            return PhotoInventory.Instance != null ? PhotoInventory.Instance.SellAllUnsold() : 0;
        }
    }
}