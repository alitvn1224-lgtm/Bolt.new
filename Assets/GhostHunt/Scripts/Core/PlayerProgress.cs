using System;
using UnityEngine;
namespace GhostHunt
{
    [Serializable] public class SaveData
    {
        public int level=1,xp,coins=120,captures,failedSummons,evidence;
        public string equippedTool="Flashlight";
        public int flashlightLevel,emfLevel,saltLevel,spiritBoxLevel,cameraLevel;
        public int careerMissionIndex,careerScore,lastGroupScore,lastGroupCaptures;
    }
    public sealed class PlayerProgress : MonoBehaviour
    {
        public static PlayerProgress Instance { get; private set; }
        public SaveData Data { get; private set; }
        public event Action Changed;
        const string Key="gh_save_v3";
        void Awake()
        {
            if(Instance!=null&&Instance!=this){Destroy(gameObject);return;}
            Instance=this;DontDestroyOnLoad(gameObject);
            try{Data=JsonUtility.FromJson<SaveData>(PlayerPrefs.GetString(Key,""));}catch{Data=null;}
            if(Data==null)Data=new SaveData();
            Data.level=Mathf.Max(1,Data.level);Data.coins=Mathf.Max(0,Data.coins);
        }
        public void AddXp(int amount)
        {
            Data.xp+=Mathf.Max(0,amount);
            while(Data.xp>=Data.level*100){Data.xp-=Data.level*100;Data.level++;Data.coins+=50;}
            Save();
        }
        public void AddCoins(int amount){Data.coins=Mathf.Max(0,Data.coins+amount);Save();}
        public bool SpendCoins(int amount)
        {
            if(amount<=0)return true;if(Data.coins<amount)return false;
            Data.coins-=amount;Save();return true;
        }
        public void Capture(int bonusXp=35,int bonusCoins=20){Data.captures++;Data.coins+=bonusCoins;AddXp(bonusXp);}
        public void AddEvidence(){Data.evidence++;AddXp(5);}
        public void FailSummon(){Data.failedSummons++;Save();}
        public void Equip(string tool){Data.equippedTool=tool;Save();}
        public int GetToolLevel(string tool)
        {
            switch(tool){case "Flashlight":return Data.flashlightLevel;case "EMF":return Data.emfLevel;
            case "Salt":return Data.saltLevel;case "SpiritBox":return Data.spiritBoxLevel;case "Camera":return Data.cameraLevel;default:return 0;}
        }
        public bool UpgradeTool(string tool)
        {
            int level=GetToolLevel(tool),cost=UpgradeCost(level);if(!SpendCoins(cost))return false;
            switch(tool){case "Flashlight":Data.flashlightLevel++;break;case "EMF":Data.emfLevel++;break;
            case "Salt":Data.saltLevel++;break;case "SpiritBox":Data.spiritBoxLevel++;break;case "Camera":Data.cameraLevel++;break;default:return false;}
            Save();return true;
        }
        public static int UpgradeCost(int currentLevel)=>80+currentLevel*70;
        public float CameraQualityBonus()=>0.04f*Data.cameraLevel;
        public float ToolPowerBonus(string tool)=>0.08f*GetToolLevel(tool);
        public void AdvanceCareerMission(){Data.careerMissionIndex++;Data.careerScore+=25;Save();}
        public void SaveGroupResult(int score,int captures){Data.lastGroupScore=score;Data.lastGroupCaptures=captures;Save();}
        public void Save()
        {
            if(Data==null)Data=new SaveData();PlayerPrefs.SetString(Key,JsonUtility.ToJson(Data));PlayerPrefs.Save();Changed?.Invoke();
        }
        public void ResetProgress(){Data=new SaveData();Save();}
    }
}