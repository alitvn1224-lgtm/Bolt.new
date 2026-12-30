using UnityEngine;

namespace GhostHunt
{
    public sealed class HuntCamera : MonoBehaviour
    {
        [SerializeField] Camera viewCamera;
        [SerializeField] float maxDistance = 6f;
        void Awake() { if (!viewCamera) viewCamera = Camera.main; }
        public bool Capture()
        {
            if (!viewCamera) return false;
            Ray ray = new Ray(viewCamera.transform.position, viewCamera.transform.forward);
            if (Physics.SphereCast(ray, .22f, out var hit, maxDistance))
            {
                var ghost = hit.collider.GetComponentInParent<GhostActor>();
                if (ghost && ghost.CanCapture())
                {
                    ghost.Captured();
                    EncounterDirector.Instance?.NotifyCaptured(ghost);
                    PlayerProgress.Instance?.Capture();
                    return true;
                }
            }
            return false;
        }
    }
}