using UnityEngine;

namespace GhostHunt
{
    public sealed class GhostActor : MonoBehaviour
    {
        [SerializeField] string entityId = "whisperer";
        [SerializeField] float escapeAfter = 18f;
        float age;
        bool activeEncounter;
        public string EntityId => entityId;
        public bool IsManifest => activeEncounter;

        public void Manifest()
        {
            activeEncounter = true; age = 0;
            foreach (var r in GetComponentsInChildren<Renderer>(true)) r.enabled = true;
        }

        void Update()
        {
            if (!activeEncounter) return;
            age += Time.deltaTime;
            transform.Rotate(0, 12f * Time.deltaTime, 0);
            if (age >= escapeAfter) Escape();
        }

        public void ReactToTool(string tool)
        {
            if (!activeEncounter) return;
            if (tool == "Salt" || tool == "EMF") Escape();
        }
        public void Escape() { activeEncounter = false; Destroy(gameObject); }
    }
}
