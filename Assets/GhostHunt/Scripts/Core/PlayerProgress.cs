using System;
using UnityEngine;

namespace GhostHunt
{
    [Serializable] public class SaveData
    {
        public int level = 1, xp, coins = 100, captures, failedSummons, evidence;
        public string equippedTool = "Flashlight";
    }
    public sealed class PlayerProgress : MonoBehaviour
    {
        public static PlayerProgress Instance { get; private set; }
        public SaveData Data { get; private set; }
        public event Action Changed;
        const string Key = "gh_save_v2";
        void Awake()
        {
            if (Instance != null && Instance != this) { Destroy(gameObject); return; }
            Instance = this; DontDestroyOnLoad(gameObject);
            try { Data = JsonUtility.FromJson<SaveData>(PlayerPrefs.GetString(Key, "")); }
            catch { Data = null; }
            if (Data == null) Data = new SaveData();
            Data.level = Mathf.Max(1, Data.level);
            Data.coins = Mathf.Max(0, Data.coins);
        }
        public void AddXp(int amount)
        {
            Data.xp += Mathf.Max(0, amount);
            while (Data.xp >= Data.level * 100)
            {
                Data.xp -= Data.level * 100;
                Data.level++;
                Data.coins += 50;
            }
            Save();
        }
        public void Capture()
        {
            Data.captures++;
            Data.coins += 20;
            AddXp(35);
            SessionObjectives.Instance?.Captured();
        }
        public void AddEvidence()
        {
            Data.evidence++;
            AddXp(5);
        }
        public void FailSummon() { Data.failedSummons++; Save(); }
        public void Equip(string tool) { Data.equippedTool = tool; Save(); }
        public void Save()
        {
            if (Data == null) Data = new SaveData();
            PlayerPrefs.SetString(Key, JsonUtility.ToJson(Data));
            PlayerPrefs.Save();
            Changed?.Invoke();
        }
        public void ResetProgress()
        {
            Data = new SaveData();
            Save();
        }
    }
}