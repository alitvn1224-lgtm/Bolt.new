using System;
namespace GhostHunt
{
    [Serializable] public class GhostDefinition
    {
        public string id, displayName;
        public float baseLifetime, captureResistance, baseValue;
        public bool rare;
        public GhostDefinition(string id, string displayName, float baseLifetime, float captureResistance, float baseValue, bool rare = false)
        { this.id=id; this.displayName=displayName; this.baseLifetime=baseLifetime; this.captureResistance=captureResistance; this.baseValue=baseValue; this.rare=rare; }
    }
    public static class GhostCatalog
    {
        public static readonly GhostDefinition[] All = {
            new GhostDefinition("whisperer","نجواگر",34f,0.8f,40f),
            new GhostDefinition("watcher","ناظر",28f,1.1f,55f),
            new GhostDefinition("echo","پژواک",40f,0.6f,35f),
            new GhostDefinition("shade","سایه",24f,1.4f,70f,true),
            new GhostDefinition("bound","زنجیری",36f,1.0f,60f),
            new GhostDefinition("hollow","تهی",22f,1.6f,90f,true)
        };
        public static GhostDefinition Get(string id)
        { for(int i=0;i<All.Length;i++) if(All[i].id==id) return All[i]; return All[0]; }
        public static GhostDefinition RandomCommon()
        {
            int safety=0;
            while(safety++<24) { var g=All[UnityEngine.Random.Range(0,All.Length)]; if(!g.rare) return g; }
            return All[0];
        }
        public static GhostDefinition RandomAny(float rareChance=0.12f)
        {
            if(UnityEngine.Random.value<rareChance)
                for(int i=0;i<All.Length;i++) if(All[i].rare && UnityEngine.Random.value<0.55f) return All[i];
            return RandomCommon();
        }
    }
}