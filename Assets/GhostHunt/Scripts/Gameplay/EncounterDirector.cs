using System;
using UnityEngine;

namespace GhostHunt
{
    public sealed class EncounterDirector : MonoBehaviour
    {
        public static EncounterDirector Instance { get; private set; }
        [SerializeField] Camera arCamera;
        [SerializeField] GhostActor ghostPrefab;
        [SerializeField] float minDelay = 18f, maxDelay = 34f;
        [SerializeField] int maxEncounters = 1;
        float nextAt, tension;
        GhostActor current;
        public static event Action<GhostActor> GhostEscaped;
        public static event Action<GhostActor> GhostAppeared;
        public float Tension => tension;
        void Awake() { Instance = this; }
        void Start() { if (!arCamera) arCamera = Camera.main; Schedule(); }
        void Update()
        {
            tension = Mathf.MoveTowards(tension, current ? 1f : 0f, Time.deltaTime * .035f);
            if (Time.time < nextAt || !ghostPrefab || !arCamera || (current && current.IsManifest)) return;
            Spawn(); Schedule();
        }
        void Spawn()
        {
            Vector3 p = arCamera.transform.position + arCamera.transform.forward * UnityEngine.Random.Range(2.2f, 3.8f);
            p += arCamera.transform.right * UnityEngine.Random.Range(-1.25f, 1.25f);
            p.y = arCamera.transform.position.y + UnityEngine.Random.Range(-.15f, .35f);
            current = Instantiate(ghostPrefab, p, Quaternion.identity);
            current.Configure("whisperer", "نجواگر", UnityEngine.Random.Range(28f, 42f), .8f);
            current.Manifest(); GhostAppeared?.Invoke(current);
        }
        void Schedule()
        {
            float difficulty = PlayerProgress.Instance ? Mathf.Clamp(PlayerProgress.Instance.Data.level * .7f, 0, 8) : 0;
            nextAt = Time.time + Mathf.Max(9f, UnityEngine.Random.Range(minDelay, maxDelay) - difficulty);
        }
        public static void NotifyEscaped(GhostActor ghost)
        {
            GhostEscaped?.Invoke(ghost);
            if (Instance && Instance.current == ghost) Instance.current = null;
        }
        public void NotifyCaptured(GhostActor ghost)
        {
            if (current == ghost) current = null;
            tension = Mathf.Max(0, tension - .35f);
        }
    }
}