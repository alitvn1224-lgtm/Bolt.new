using UnityEngine;

namespace GhostHunt
{
    public sealed class GhostActor : MonoBehaviour
    {
        [SerializeField] string entityId = "whisperer";
        [SerializeField] string displayName = "نجواگر";
        [SerializeField] float escapeAfter = 34f;
        [SerializeField] float captureResistance = 1f;
        float age, phase;
        bool activeEncounter;
        Vector3 startScale;
        Renderer body;
        public string EntityId => entityId;
        public string DisplayName => displayName;
        public bool IsManifest => activeEncounter;
        public float RemainingTime => Mathf.Max(0, escapeAfter - age);

        void Awake()
        {
            body = GetComponentInChildren<Renderer>();
            startScale = transform.localScale;
            phase = Random.Range(0f, 6.28f);
        }
        public void Configure(string id, string title, float lifetime, float resistance)
        {
            entityId = id; displayName = title;
            escapeAfter = lifetime; captureResistance = resistance;
        }
        public void Manifest()
        {
            activeEncounter = true; age = 0;
            if (body) body.enabled = true;
        }
        void Update()
        {
            if (!activeEncounter) return;
            age += Time.deltaTime;
            phase += Time.deltaTime;
            transform.Rotate(0, 18f * Time.deltaTime, 0, Space.World);
            transform.position += Vector3.up * Mathf.Sin(phase * 1.4f) * .0018f;
            float pulse = 1f + Mathf.Sin(phase * 2.2f) * .055f;
            transform.localScale = startScale * pulse;
            if (age >= escapeAfter) Escape();
        }
        public bool ReactToTool(string tool)
        {
            if (!activeEncounter) return false;
            if (tool == "EMF") { escapeAfter -= 5f; return true; }
            if (tool == "Salt") { escapeAfter -= 11f; return true; }
            if (tool == "Flashlight") { escapeAfter += 2f; return true; }
            if (tool == "SpiritBox") { escapeAfter -= 3f; return true; }
            return false;
        }
        public bool CanCapture() => activeEncounter && age > captureResistance;
        public void Escape()
        {
            if (!activeEncounter) return;
            activeEncounter = false;
            EncounterDirector.NotifyEscaped(this);
            Destroy(gameObject);
        }
        public void Captured()
        {
            if (!activeEncounter) return;
            activeEncounter = false;
            Destroy(gameObject);
        }
    }
}