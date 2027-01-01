using System.Collections.Generic;
using UnityEngine;
namespace GhostHunt
{
    public sealed class PlayerToolController : MonoBehaviour
    {
        [SerializeField] Camera viewCamera;[SerializeField] float range=6.5f;
        readonly Dictionary<string,float> readyAt=new Dictionary<string,float>();
        void Awake(){if(!viewCamera)viewCamera=Camera.main;}
        public string UseEquippedTool()
        {
            if(!viewCamera||PlayerProgress.Instance==null)return "ابزار آماده نیست.";
            string tool=PlayerProgress.Instance.Data.equippedTool;
            if(readyAt.TryGetValue(tool,out var ready)&&Time.time<ready)return $"ابزار هنوز آماده نیست: {Mathf.CeilToInt(ready-Time.time)} ثانیه";
            var ghost=EncounterDirector.Instance?EncounterDirector.Instance.Current:null;
            if(!ghost)return "ابزار چیزی حس نمی‌کند.";
            float power=1f+PlayerProgress.Instance.ToolPowerBonus(tool);var cam=viewCamera.transform;string result;
            switch(tool)
            {
                case "Flashlight":if(!IsAimedAt(ghost))return "نور به چیزی نخورد.";ghost.Reveal(4f*power);result="نور روح را آشکار کرد. الان عکس بگیر!";break;
                case "Salt":if(!IsAimedAt(ghost))return "نمک به روح نرسید.";if(!ghost.Salt(8f*power))return "این روح را قبلاً با نمک نگه داشته‌ای.";result="نمک روح را زمین‌گیر کرد.";break;
                case "EMF":float distance=Vector3.Distance(cam.position,ghost.transform.position);result=$"EMF: {GhostSense.Direction(cam,ghost.transform.position)} فاصله حدود {distance:0} متر";break;
                case "SpiritBox":bool rare=GhostCatalog.Get(ghost.EntityId).rare;result=$"صدایی می‌گوید: «{ghost.DisplayName}»"+(rare?" (نادر)":"")+$"\nحدود {Mathf.CeilToInt(ghost.RemainingTime)} ثانیه می‌ماند.";break;
                default:return "این ابزار کاری نمی‌کند.";
            }
            readyAt[tool]=Time.time+8f/power;return result;
        }
        bool IsAimedAt(GhostActor ghost)
        {
            return Physics.SphereCast(viewCamera.transform.position,0.22f,viewCamera.transform.forward,out var hit,range)
                &&hit.collider.GetComponentInParent<GhostActor>()==ghost;
        }
    }
}