using UnityEngine;

namespace GhostHunt
{
    [RequireComponent(typeof(AudioSource))]
    public sealed class AtmosphereDirector : MonoBehaviour
    {
        AudioSource source;
        float nextPulse;
        void Awake()
        {
            source = GetComponent<AudioSource>();
            source.playOnAwake = false; source.loop = false; source.spatialBlend = 0;
            Schedule();
        }
        void Update()
        {
            if (Time.time < nextPulse || source.isPlaying) return;
            if (EncounterDirector.Instance && EncounterDirector.Instance.Tension > .2f)
                PlayDreadTone();
            Schedule();
        }
        void Schedule() { nextPulse = Time.time + Random.Range(13f, 31f); }
        void PlayDreadTone()
        {
            int length = 22050;
            var clip = AudioClip.Create("LowPresence", length, 1, 22050, false);
            float[] samples = new float[length];
            float baseHz = Random.Range(48f, 72f);
            for (int i=0;i<length;i++)
            {
                float t = i / 22050f;
                float fade = Mathf.Sin(Mathf.PI * t);
                samples[i] = (Mathf.Sin(2*Mathf.PI*baseHz*t) * .12f + Mathf.Sin(2*Mathf.PI*(baseHz*1.51f)*t)*.035f) * fade;
            }
            clip.SetData(samples,0); source.clip=clip; source.Play();
        }
    }
}