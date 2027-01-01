using UnityEngine;

namespace GhostHunt
{
    public static class GhostSense
    {
        /// <summary>Where the target is, relative to where the phone is pointing.</summary>
        public static string Direction(Transform viewer, Vector3 target)
        {
            var forward = Vector3.ProjectOnPlane(viewer.forward, Vector3.up);
            if (forward.sqrMagnitude < 0.001f) forward = Vector3.ProjectOnPlane(viewer.up, Vector3.up);
            var to = Vector3.ProjectOnPlane(target - viewer.position, Vector3.up);
            float angle = Vector3.SignedAngle(forward, to, Vector3.up);
            if (Mathf.Abs(angle) < 20f) return "روبه‌رویت است.";
            if (Mathf.Abs(angle) > 135f) return "پشت سرت است.";
            return angle > 0f ? "سمت راستت است." : "سمت چپت است.";
        }
    }
}