using UnityEngine;
namespace GhostHunt
{
    public sealed class GhostActor : MonoBehaviour
    {
        const float HiddenAlpha=0.28f,RevealedAlpha=0.9f;
        [SerializeField] string entityId="whisperer",displayName="نجواگر";
        [SerializeField] float escapeAfter=34f,captureResistance=1f;
        float age,phase,lifetime,revealedFor;
        bool activeEncounter,salted;
        Vector3 startScale,anchor;
        Renderer body;MaterialPropertyBlock block;
        public string EntityId=>entityId;
        public string DisplayName=>displayName;
        public bool IsManifest=>activeEncounter;
        public bool IsRevealed=>revealedFor>0f;
        public float RemainingTime=>Mathf.Max(0f,escapeAfter-age);
        public float LifeFraction=>lifetime>0.01f?Mathf.Clamp01(RemainingTime/lifetime):0f;
        void Awake()
        {
            body=GetComponentInChildren<Renderer>();block=new MaterialPropertyBlock();
            startScale=transform.localScale;phase=Random.Range(0f,6.28f);lifetime=escapeAfter;
        }
        public void Configure(string id,string title,float life,float resistance)
        {entityId=id;displayName=title;escapeAfter=life;lifetime=life;captureResistance=resistance;}
        public void Manifest()
        {
            activeEncounter=true;age=0f;anchor=transform.position;
            if(body)body.enabled=true;SetAlpha(HiddenAlpha);
        }
        void Update()
        {
            if(!activeEncounter)return;
            age+=Time.deltaTime;phase+=Time.deltaTime;
            transform.Rotate(0f,18f*Time.deltaTime,0f,Space.World);
            transform.position=anchor+Vector3.up*(Mathf.Sin(phase*1.4f)*0.08f);
            float pulse=1f+Mathf.Sin(phase*2.2f)*0.055f;transform.localScale=startScale*pulse;
            if(revealedFor>0f){revealedFor-=Time.deltaTime;if(revealedFor<=0f)SetAlpha(HiddenAlpha);}
            if(age>=escapeAfter)Escape();
        }
        public void Reveal(float seconds){revealedFor=seconds;SetAlpha(RevealedAlpha);}
        public bool Salt(float extraSeconds){if(salted)return false;salted=true;escapeAfter+=extraSeconds;return true;}
        void SetAlpha(float alpha)
        {
            if(!body)return;block.SetColor("_Color",new Color(0.48f,0.78f,1f,alpha));body.SetPropertyBlock(block);
        }
        public bool CanCapture()=>activeEncounter&&age>captureResistance;
        public void Escape(){if(!activeEncounter)return;activeEncounter=false;EncounterDirector.NotifyEscaped(this);Destroy(gameObject);}
        public void Captured(){if(!activeEncounter)return;activeEncounter=false;Destroy(gameObject);}
    }
}