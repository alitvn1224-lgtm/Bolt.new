using UnityEngine;

namespace GhostHunt
{
    public sealed class PlayerToolController : MonoBehaviour
    {
        [SerializeField] Camera viewCamera;
        [SerializeField] float range = 5f;
        void Awake() { if (!viewCamera) viewCamera = Camera.main; }
        public void UseEquippedTool()
        {
            if (!viewCamera || PlayerProgress.Instance == null) return;
            if (Physics.Raycast(viewCamera.transform.position, viewCamera.transform.forward, out var hit, range))
            {
                var ghost = hit.collider.GetComponentInParent<GhostActor>();
                if (ghost) ghost.ReactToTool(PlayerProgress.Instance.Data.equippedTool);
            }
        }
        public void EquipFlashlight() => PlayerProgress.Instance?.Equip("Flashlight");
        public void EquipEmf() => PlayerProgress.Instance?.Equip("EMF");
        public void EquipSalt() => PlayerProgress.Instance?.Equip("Salt");
        public void EquipSpiritBox() => PlayerProgress.Instance?.Equip("SpiritBox");
    }
}
