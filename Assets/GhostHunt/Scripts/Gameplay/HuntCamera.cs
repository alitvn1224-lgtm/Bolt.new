using UnityEngine;
namespace GhostHunt
{
    public sealed class HuntCamera : MonoBehaviour
    {
        [SerializeField] Camera viewCamera;[SerializeField] float maxDistance=6.5f;
        void Awake(){if(!viewCamera)viewCamera=Camera.main;}
        public bool TryCapture(out PhotoEntry photo)
        {
            photo=null;if(!viewCamera)return false;
            Ray ray=new Ray(viewCamera.transform.position,viewCamera.transform.forward);
            if(!Physics.SphereCast(ray,0.22f,out var hit,maxDistance))return false;
            var ghost=hit.collider.GetComponentInParent<GhostActor>();
            if(ghost==null||!ghost.CanCapture())return false;
            float quality=PhotoQuality.Evaluate(ghost,viewCamera);
            string modeLabel=GameFlow.Instance!=null?GameFlow.Instance.CurrentMode.ToString():"FreeHunt";
            ghost.Captured();EncounterDirector.Instance?.NotifyCaptured(ghost);
            int xp=Mathf.RoundToInt(25+quality*30),coins=Mathf.RoundToInt(10+quality*25);
            PlayerProgress.Instance?.Capture(xp,coins);
            if(PhotoInventory.Instance!=null)photo=PhotoInventory.Instance.AddPhoto(ghost.EntityId,ghost.DisplayName,quality,modeLabel);
            SessionObjectives.Instance?.Captured(quality,GhostCatalog.Get(ghost.EntityId).rare);
            if(GameFlow.Instance!=null&&GameFlow.Instance.CurrentMode==GameMode.GroupHunt)
                GroupSession.Instance?.AddCaptureScore(Mathf.RoundToInt(20+quality*40));
            return true;
        }
        public bool Capture(){return TryCapture(out _);}
    }
}