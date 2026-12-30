using UnityEngine;

namespace GhostHunt
{
    public sealed class HuntCamera : MonoBehaviour
    {
        [SerializeField] Camera viewCamera;
        [SerializeField] float maxDistance = 5f;
        void Awake() { if (!viewCamera) viewCamera = Camera.main; }
        public void Capture()
        {
            if (!viewCamera) return;
            if (Physics.Raycast(viewCamera.transform.position, viewCamera.transform.forward, out var hit, maxDistance))
            {
                var ghost = hit.collider.GetComponentInParent<GhostActor>();
                if (ghost && ghost.IsManifest) { ghost.Escape(); PlayerProgress.Instance?.Capture(); }
            }
        }
    }
}
