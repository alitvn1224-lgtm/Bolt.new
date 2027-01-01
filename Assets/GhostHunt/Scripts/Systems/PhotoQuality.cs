using UnityEngine;
namespace GhostHunt
{
    public static class PhotoQuality
    {
        public static float Evaluate(GhostActor ghost, Camera cam)
        {
            if (ghost == null || cam == null) return 0f;
            Vector3 toGhost = ghost.transform.position - cam.transform.position;
            float distance = toGhost.magnitude;
            float distScore = 1f - Mathf.InverseLerp(1.2f, 6.5f, distance);
            float facing = Vector3.Dot(cam.transform.forward, toGhost.normalized);
            float facingScore = Mathf.Clamp01((facing - 0.55f) / 0.45f);
            float lifeScore = ghost.LifeFraction;
            float revealBonus = ghost.IsRevealed ? 0.15f : 0f;
            float cameraBonus = PlayerProgress.Instance != null ? PlayerProgress.Instance.CameraQualityBonus() : 0f;
            float raw = distScore * 0.35f + facingScore * 0.35f + lifeScore * 0.30f + cameraBonus + revealBonus;
            return Mathf.Clamp01(raw);
        }
    }
}