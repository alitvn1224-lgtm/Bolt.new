using System;
using UnityEngine;
namespace GhostHunt
{
    public sealed class EncounterDirector : MonoBehaviour
    {
        public static EncounterDirector Instance { get; private set; }
        [SerializeField] Camera arCamera;
        [SerializeField] GhostActor ghostPrefab;
        [SerializeField] float minDelay=10f,maxDelay=22f;
        float nextAt,tension;
        GhostActor current;
        GameMode mode=GameMode.None;
        bool spawningEnabled;
        public static event Action<GhostActor> GhostEscaped;
        public static event Action<GhostActor> GhostAppeared;
        public float Tension=>tension;
        public GhostActor Current=>current;
        void Awake(){Instance=this;}
        void Start(){if(!arCamera)arCamera=Camera.main;}
        public void OnModeChanged(GameMode newMode)
        {
            mode=newMode;
            spawningEnabled=newMode==GameMode.FreeHunt||newMode==GameMode.Career||
                (newMode==GameMode.GroupHunt&&GroupSession.Instance!=null&&GroupSession.Instance.BoardLocked);
            if(current!=null){Destroy(current.gameObject);current=null;}
            ScheduleFirst();
        }
        public void NotifyBoardLocked()
        {
            if(mode!=GameMode.GroupHunt)return;spawningEnabled=true;ScheduleFirst();
        }
        void Update()
        {
            tension=Mathf.MoveTowards(tension,current?1f:0f,Time.deltaTime*0.035f);
            if(!spawningEnabled||current!=null||Time.time<nextAt||!ghostPrefab||!arCamera)return;
            Spawn();
        }
        void Spawn()
        {
            bool group=mode==GameMode.GroupHunt;var cam=arCamera.transform;
            var forward=Vector3.ProjectOnPlane(cam.forward,Vector3.up);
            if(forward.sqrMagnitude<0.001f)forward=Vector3.ProjectOnPlane(cam.up,Vector3.up);
            float spread=group?30f:60f;
            var direction=Quaternion.AngleAxis(UnityEngine.Random.Range(-spread,spread),Vector3.up)*forward.normalized;
            float distance=group?UnityEngine.Random.Range(1.6f,2.4f):UnityEngine.Random.Range(2.2f,3.8f);
            var position=cam.position+direction*distance+Vector3.up*UnityEngine.Random.Range(-0.25f,0.25f);
            float rareChance=mode==GameMode.Career?0.18f:0.10f;
            if(SessionObjectives.Instance!=null&&SessionObjectives.Instance.NeedsRare)rareChance=0.5f;
            var def=GhostCatalog.RandomAny(rareChance);
            current=Instantiate(ghostPrefab,position,Quaternion.identity);
            float life=def.baseLifetime*UnityEngine.Random.Range(0.9f,1.15f);
            if(group)life*=0.55f;
            current.Configure(def.id,def.displayName,life,def.captureResistance);
            current.Manifest();GhostAppeared?.Invoke(current);
        }
        void ScheduleFirst(){nextAt=Time.time+UnityEngine.Random.Range(5f,10f);}
        void Schedule()
        {
            float difficulty=PlayerProgress.Instance?Mathf.Clamp(PlayerProgress.Instance.Data.level*0.5f,0f,5f):0f;
            float min=minDelay,max=maxDelay;if(mode==GameMode.GroupHunt){min=10f;max=22f;}
            nextAt=Time.time+Mathf.Max(6f,UnityEngine.Random.Range(min,max)-difficulty);
        }
        public static void NotifyEscaped(GhostActor ghost)
        {
            if(Instance&&Instance.current==ghost){Instance.current=null;Instance.Schedule();}
            GhostEscaped?.Invoke(ghost);
        }
        public void NotifyCaptured(GhostActor ghost)
        {
            if(current!=ghost)return;current=null;tension=Mathf.Max(0f,tension-0.35f);Schedule();
        }
    }
}