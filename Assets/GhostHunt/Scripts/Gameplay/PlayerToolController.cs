using UnityEngine;

namespace GhostHunt
{
    public sealed class PlayerToolController : MonoBehaviour
    {
        [SerializeField] Camera viewCamera;
        [SerializeField] float range = 6f;
        void Awake() { if (!viewCamera) viewCamera = Camera.main; }
        public bool UseEquippedTool()
        {
            if (!viewCamera || PlayerProgress.Instance == null) return false;
            if (Physics.SphereCast(viewCamera.transform.position, .2f, viewCamera.transform.forward, out var hit, range))
            {
                var ghost = hit.collider.GetComponentInParent<GhostActor>();
                if (ghost) return ghost.ReactToTool(PlayerProgress.Instance.Data.equippedTool);
            }
            return false;
        }
        public void EquipFlashlight() => PlayerProgress.Instance?.Equip("Flashlight");
        public void EquipEmf() => PlayerProgress.Instance?.Equip("EMF");
        public void EquipSalt() => PlayerProgress.Instance?.Equip("Salt");
        public void EquipSpiritBox() => PlayerProgress.Instance?.Equip("SpiritBox");
    }
}