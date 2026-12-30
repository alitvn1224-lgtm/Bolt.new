using System;
using UnityEngine;

namespace GhostHunt
{
    [Serializable] public class SaveData
    {
        public int level = 1, xp, coins = 100, captures, failedSummons;
        public string equippedTool = "Flashlight";
    }

    public sealed class PlayerProgress : MonoBehaviour
    {
        public static PlayerProgress Instance { get; private set; }
        public SaveData Data { get; private set; }
        public event Action Changed;
        const string Key = "gh_save_v1";

        void Awake()
        {
            if (Instance != null && Instance != this) { Destroy(gameObject); return; }
            Instance = this; DontDestroyOnLoad(gameObject);
            Data = JsonUtility.FromJson<SaveData>(PlayerPrefs.GetString(Key, ""));
            if (Data == null) Data = new SaveData();
        }

        public void AddXp(int amount)
        {
            Data.xp += Mathf.Max(0, amount);
            while (Data.xp >= Data.level * 100) { Data.xp -= Data.level * 100; Data.level++; Data.coins += 50; }
            Save();
        }
        public void Capture() { Data.captures++; Data.coins += 20; AddXp(35); }
        public void FailSummon() { Data.failedSummons++; Save(); }
        public void Equip(string tool) { Data.equippedTool = tool; Save(); }
        public void Save() { PlayerPrefs.SetString(Key, JsonUtility.ToJson(Data)); PlayerPrefs.Save(); Changed?.Invoke(); }
    }
}
