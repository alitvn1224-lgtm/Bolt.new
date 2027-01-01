using System;
using System.Collections.Generic;
using UnityEngine;
namespace GhostHunt
{
    [Serializable] public class PhotoEntry
    {
        public string id, entityId, displayName;
        public float quality;
        public int estimatedValue;
        public string mode;
        public long capturedAtUnix;
        public bool sold;
    }
    public sealed class PhotoInventory : MonoBehaviour
    {
        public static PhotoInventory Instance { get; private set; }
        readonly List<PhotoEntry> photos = new List<PhotoEntry>();
        public IReadOnlyList<PhotoEntry> Photos => photos;
        public event Action Changed;
        const string Key = "gh_photos_v1";
        void Awake()
        {
            if (Instance != null && Instance != this) { Destroy(gameObject); return; }
            Instance = this; DontDestroyOnLoad(gameObject); Load();
        }
        public PhotoEntry AddPhoto(string entityId, string displayName, float quality, string mode)
        {
            quality = Mathf.Clamp01(quality);
            var def = GhostCatalog.Get(entityId);
            int value = Mathf.RoundToInt(def.baseValue * (0.45f + quality * 1.35f));
            if (def.rare) value = Mathf.RoundToInt(value * 1.4f);
            var entry = new PhotoEntry {
                id = Guid.NewGuid().ToString("N"), entityId = entityId, displayName = displayName,
                quality = quality, estimatedValue = Mathf.Max(5, value), mode = mode,
                capturedAtUnix = DateTimeOffset.UtcNow.ToUnixTimeSeconds(), sold = false
            };
            photos.Add(entry); Save(); Changed?.Invoke(); return entry;
        }
        public int SellPhoto(string photoId)
        {
            for (int i = 0; i < photos.Count; i++)
            {
                if (photos[i].id != photoId || photos[i].sold) continue;
                int coins = photos[i].estimatedValue; photos.RemoveAt(i);
                PlayerProgress.Instance?.AddCoins(coins); Save(); Changed?.Invoke(); return coins;
            }
            return 0;
        }
        public int SellAllUnsold()
        {
            int total = 0;
            for (int i = 0; i < photos.Count; i++) if (!photos[i].sold) total += photos[i].estimatedValue;
            photos.Clear();
            if (total > 0) PlayerProgress.Instance?.AddCoins(total);
            Save(); Changed?.Invoke(); return total;
        }
        public int UnsoldCount()
        {
            int n = 0; for (int i = 0; i < photos.Count; i++) if (!photos[i].sold) n++; return n;
        }
        [Serializable] class PhotoListWrapper { public List<PhotoEntry> items = new List<PhotoEntry>(); }
        void Save()
        {
            var wrap = new PhotoListWrapper { items = photos };
            PlayerPrefs.SetString(Key, JsonUtility.ToJson(wrap)); PlayerPrefs.Save();
        }
        void Load()
        {
            photos.Clear(); string raw = PlayerPrefs.GetString(Key, "");
            if (string.IsNullOrEmpty(raw)) return;
            try { var wrap = JsonUtility.FromJson<PhotoListWrapper>(raw); if (wrap?.items != null) photos.AddRange(wrap.items); }
            catch { }
        }
    }
}