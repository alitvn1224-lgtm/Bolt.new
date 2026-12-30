using UnityEngine;

namespace GhostHunt
{
    public sealed class EncounterDirector : MonoBehaviour
    {
        [SerializeField] Camera arCamera;
        [SerializeField] GhostActor ghostPrefab;
        [SerializeField] float minDelay = 12f, maxDelay = 28f;
        float nextAt;
        void Start() { if (!arCamera) arCamera = Camera.main; Schedule(); }
        void Update()
        {
            if (Time.time < nextAt || !ghostPrefab || !arCamera) return;
            Vector3 p = arCamera.transform.position + arCamera.transform.forward * Random.Range(1.8f, 3.2f);
            p += arCamera.transform.right * Random.Range(-1.1f, 1.1f);
            var ghost = Instantiate(ghostPrefab, p, Quaternion.identity);
            ghost.Manifest(); Schedule();
        }
        void Schedule() { nextAt = Time.time + Random.Range(minDelay, maxDelay); }
    }
}
