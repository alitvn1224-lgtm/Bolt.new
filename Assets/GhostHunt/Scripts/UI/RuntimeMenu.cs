using UnityEngine;
using UnityEngine.UI;
using UnityEngine.EventSystems;
#if ENABLE_INPUT_SYSTEM
using UnityEngine.InputSystem.UI;
#endif
namespace GhostHunt
{
    public sealed class RuntimeMenu : MonoBehaviour
    {
        [SerializeField] HuntCamera huntCamera;
        [SerializeField] PlayerToolController tools;
        [SerializeField] SpiritBoard board;
        Transform root,modePanel,huntPanel,groupPanel,shopPanel;
        Text status,objective,feedback,namePreview;
        InputField nameInput;
        Text[] upgrades=new Text[5];
        GameObject crosshair,finishGroup;
        GroupHuntMode groupMode;FreeHuntMode freeMode;CareerMode careerMode;

        void Start()
        {
            if(!huntCamera)huntCamera=FindFirstObjectByType<HuntCamera>();
            if(!tools)tools=FindFirstObjectByType<PlayerToolController>();
            if(!board)board=FindFirstObjectByType<SpiritBoard>();
            freeMode=GetComponent<FreeHuntMode>()??gameObject.AddComponent<FreeHuntMode>();
            groupMode=GetComponent<GroupHuntMode>()??gameObject.AddComponent<GroupHuntMode>();
            careerMode=GetComponent<CareerMode>()??gameObject.AddComponent<CareerMode>();
            EnsureEventSystem();BuildUI();
            if(PlayerProgress.Instance)PlayerProgress.Instance.Changed+=Refresh;
            if(PhotoInventory.Instance)PhotoInventory.Instance.Changed+=Refresh;
            if(SessionObjectives.Instance)SessionObjectives.Instance.Changed+=Refresh;
            EncounterDirector.GhostAppeared+=OnGhostAppeared;
            ShowModeSelect();
        }
        void OnDestroy()
        {
            if(PlayerProgress.Instance)PlayerProgress.Instance.Changed-=Refresh;
            if(PhotoInventory.Instance)PhotoInventory.Instance.Changed-=Refresh;
            if(SessionObjectives.Instance)SessionObjectives.Instance.Changed-=Refresh;
            EncounterDirector.GhostAppeared-=OnGhostAppeared;
        }
        void EnsureEventSystem()
        {
            var es=FindFirstObjectByType<EventSystem>();
            if(!es)es=new GameObject("EventSystem",typeof(EventSystem)).GetComponent<EventSystem>();
            if(es.GetComponent<BaseInputModule>())return;
#if ENABLE_INPUT_SYSTEM
            es.gameObject.AddComponent<InputSystemUIInputModule>().AssignDefaultActions();
#else
            es.gameObject.AddComponent<StandaloneInputModule>();
#endif
        }
        void BuildUI()
        {
            var safe=new GameObject("SafeArea",typeof(RectTransform),typeof(SafeArea));
            safe.transform.SetParent(transform,false);root=safe.transform;Stretch((RectTransform)root,Vector2.zero,Vector2.one);
            status=CreateText(root,"Status",32,TextAnchor.UpperCenter);
            Stretch(status.rectTransform,new Vector2(.04f,.86f),new Vector2(.96f,.99f));
            objective=CreateText(root,"Objective",30,TextAnchor.UpperCenter);
            Stretch(objective.rectTransform,new Vector2(.05f,.77f),new Vector2(.95f,.85f));
            feedback=CreateText(root,"Feedback",28,TextAnchor.UpperCenter);
            Stretch(feedback.rectTransform,new Vector2(.05f,.63f),new Vector2(.95f,.76f));
            var aim=CreateText(root,"Crosshair",64,TextAnchor.MiddleCenter);
            Stretch(aim.rectTransform,Vector2.zero,Vector2.one);aim.text="+";aim.raycastTarget=false;crosshair=aim.gameObject;
            modePanel=CreatePanel("ModePanel");
            AddButton(modePanel,"شکار آزاد",EnterFree);AddButton(modePanel,"شکار گروهی",EnterGroup);
            AddButton(modePanel,"کریر",EnterCareer);AddButton(modePanel,"فروشگاه",ShowShop);
            AddButton(modePanel,"فروش همه عکس‌ها",SellAll);
            huntPanel=CreatePanel("HuntPanel");
            AddButton(huntPanel,"ثبت عکس",Capture);AddButton(huntPanel,"استفاده از ابزار",UseTool);
            AddButton(huntPanel,"چراغ‌قوه",()=>Equip("Flashlight"));AddButton(huntPanel,"EMF",()=>Equip("EMF"));
            AddButton(huntPanel,"نمک",()=>Equip("Salt"));AddButton(huntPanel,"جعبه روح",()=>Equip("SpiritBox"));
            AddButton(huntPanel,"تخته احضار",Summon);AddButton(huntPanel,"بازگشت به منو",BackToMenu);
            finishGroup=AddButton(huntPanel,"پایان جلسه گروهی",FinishGroup).transform.parent.gameObject;
            groupPanel=CreatePanel("GroupPanel");
            for(int n=2;n<=6;n++){int count=n;AddButton(groupPanel,n+" نفر",()=>SetGroupCount(count));}
            CreateNameInput(groupPanel);AddButton(groupPanel,"ثبت اسم",RegisterName);
            AddButton(groupPanel,"قفل تخته و شروع",LockBoard);AddButton(groupPanel,"بازگشت",BackToMenu);
            shopPanel=CreatePanel("ShopPanel");
            for(int i=0;i<5;i++){int index=i;upgrades[i]=AddButton(shopPanel,ShopSystem.UpgradeLabelsFa[i],()=>BuyUpgrade(index));}
            AddButton(shopPanel,"فروش همه عکس‌ها",SellAll);AddButton(shopPanel,"بازگشت",BackToMenu);
            Canvas.ForceUpdateCanvases();
        }
        static void Stretch(RectTransform rt,Vector2 min,Vector2 max){rt.anchorMin=min;rt.anchorMax=max;rt.offsetMin=rt.offsetMax=Vector2.zero;}
        Transform CreatePanel(string name)
        {
            var go=new GameObject(name,typeof(RectTransform),typeof(Image),typeof(GridLayoutGroup),typeof(ContentSizeFitter));
            go.transform.SetParent(root,false);go.GetComponent<Image>().color=new Color(0,0,0,.62f);
            var rt=(RectTransform)go.transform;rt.anchorMin=new Vector2(0,0);rt.anchorMax=new Vector2(1,0);
            rt.pivot=new Vector2(.5f,0);rt.anchoredPosition=Vector2.zero;rt.sizeDelta=Vector2.zero;
            var grid=go.GetComponent<GridLayoutGroup>();grid.cellSize=new Vector2(500,100);grid.spacing=new Vector2(12,12);
            grid.padding=new RectOffset(16,16,16,16);grid.startCorner=GridLayoutGroup.Corner.UpperRight;
            grid.childAlignment=TextAnchor.UpperCenter;grid.constraint=GridLayoutGroup.Constraint.FixedColumnCount;grid.constraintCount=2;
            go.GetComponent<ContentSizeFitter>().verticalFit=ContentSizeFitter.FitMode.PreferredSize;
            go.SetActive(false);return go.transform;
        }
        Text AddButton(Transform parent,string label,UnityEngine.Events.UnityAction action)
        {
            var go=new GameObject(label,typeof(RectTransform),typeof(Image),typeof(Button));go.transform.SetParent(parent,false);
            go.GetComponent<Image>().color=new Color(.16f,.19f,.24f,.96f);go.GetComponent<Button>().onClick.AddListener(action);
            var t=CreateText(go.transform,"Label",34,TextAnchor.MiddleCenter);Stretch(t.rectTransform,Vector2.zero,Vector2.one);
            t.raycastTarget=false;t.text=PersianShaper.Shape(label);return t;
        }
        Text CreateText(Transform parent,string name,int size,TextAnchor anchor)
        {
            var go=new GameObject(name,typeof(RectTransform),typeof(Text));go.transform.SetParent(parent,false);
            var t=go.GetComponent<Text>();t.font=FaText.Font;t.fontSize=size;t.alignment=anchor;t.color=Color.white;
            t.horizontalOverflow=HorizontalWrapMode.Wrap;t.verticalOverflow=VerticalWrapMode.Overflow;return t;
        }
        void CreateNameInput(Transform parent)
        {
            var go=new GameObject("NameInput",typeof(RectTransform),typeof(Image),typeof(InputField));go.transform.SetParent(parent,false);
            go.GetComponent<Image>().color=new Color(.08f,.09f,.12f,1);
            var raw=CreateText(go.transform,"Raw",32,TextAnchor.MiddleCenter);Stretch(raw.rectTransform,Vector2.zero,Vector2.one);raw.color=Color.clear;
            namePreview=CreateText(go.transform,"Preview",32,TextAnchor.MiddleCenter);Stretch(namePreview.rectTransform,Vector2.zero,Vector2.one);namePreview.raycastTarget=false;
            nameInput=go.GetComponent<InputField>();nameInput.textComponent=raw;nameInput.characterLimit=16;
            nameInput.onValueChanged.AddListener(v=>namePreview.text=PersianShaper.Shape(string.IsNullOrEmpty(v)?"اسم بازیکن...":v));
            namePreview.text=PersianShaper.Shape("اسم بازیکن...");
        }
        void Show(Transform panel)
        {
            modePanel.gameObject.SetActive(panel==modePanel);huntPanel.gameObject.SetActive(panel==huntPanel);
            groupPanel.gameObject.SetActive(panel==groupPanel);shopPanel.gameObject.SetActive(panel==shopPanel);
            crosshair.SetActive(panel==huntPanel);
            finishGroup.SetActive(panel==huntPanel&&GameFlow.Instance&&GameFlow.Instance.CurrentMode==GameMode.GroupHunt);
        }
        void ShowModeSelect(){GameFlow.Instance?.SetMode(GameMode.None);Show(modePanel);Say("یکی از سه بخش را انتخاب کن.");}
        void EnterFree(){freeMode.Enter();Show(huntPanel);Say("شکار آزاد شروع شد. اطرافت را جست‌وجو کن.");}
        void EnterCareer(){careerMode.Enter();Show(huntPanel);Say(careerMode.StatusText());}
        void EnterGroup(){groupMode.Enter();nameInput.text="";Show(groupPanel);Say("تعداد نفرات را انتخاب کن و اسم‌ها را ثبت کن.");}
        void SetGroupCount(int count){groupMode.SetPlayerCount(count);Say("تعداد نفرات: "+count+"؛ اسم نفر اول را وارد کن.");}
        void RegisterName()
        {
            var s=GroupSession.Instance;if(s==null)return;
            if(!groupMode.AddPlayerName(nameInput.text)){Say("همه نفرات ثبت شده‌اند؛ تخته را قفل کن.");return;}
            nameInput.text="";Say((s.IsRosterComplete?"همه ثبت شدند. تخته را قفل کن.":"اسم نفر بعدی را بنویس.")+"\n"+s.RosterText());
        }
        void LockBoard()
        {
            if(!groupMode.LockBoard()){Say("اول اسم همه نفرات را ثبت کن.");return;}
            Show(huntPanel);Say("تخته قفل شد؛ شکار گروهی شروع شد.");
        }
        void FinishGroup(){string result=groupMode.FinishSession();ShowModeSelect();Say(result);}
        void ShowShop(){Show(shopPanel);Say("ابزارها را ارتقا بده یا عکس‌ها را بفروش.");}
        void BuyUpgrade(int index)
        {
            string tool=ShopSystem.UpgradeTools[index];
            bool ok=PlayerProgress.Instance!=null&&PlayerProgress.Instance.UpgradeTool(tool);
            Say(ok?"ارتقای "+ShopSystem.UpgradeLabelsFa[index]+" انجام شد.":"سکه کافی نیست.");
        }
        void SellAll(){int coins=PhotoInventory.Instance!=null?PhotoInventory.Instance.SellAllUnsold():0;Say(coins>0?"عکس‌ها فروخته شد: "+coins+" سکه":"عکس فروش‌نرفته‌ای نیست.");}
        void BackToMenu(){if(GroupSession.Instance!=null&&GroupSession.Instance.BoardLocked)FinishGroup();else ShowModeSelect();}
        void Refresh()
        {
            var d=PlayerProgress.Instance?PlayerProgress.Instance.Data:new SaveData();
            int photos=PhotoInventory.Instance!=null?PhotoInventory.Instance.UnsoldCount():0;
            string mode=GameFlow.Instance!=null?GameFlow.Instance.ModeLabel():"منو";
            FaText.Set(status,$"شکار ارواح | {mode}\nسطح {d.level} | تجربه {d.xp} | سکه {d.coins}\nشکارها: {d.captures} | عکس‌ها: {photos}");
            if(SessionObjectives.Instance!=null)FaText.Set(objective,SessionObjectives.Instance.CurrentObjective);
            for(int i=0;i<upgrades.Length;i++)
            {
                if(!upgrades[i])continue;
                int level=PlayerProgress.Instance?PlayerProgress.Instance.GetToolLevel(ShopSystem.UpgradeTools[i]):0;
                upgrades[i].text=PersianShaper.Shape($"{ShopSystem.UpgradeLabelsFa[i]} (سطح {level}) {PlayerProgress.UpgradeCost(level)} سکه");
            }
        }
        void Say(string s){FaText.Set(feedback,s);Refresh();}
        void OnGhostAppeared(GhostActor ghost)
        {
            var cam=Camera.main;if(cam)Say("چیزی ظاهر شد! "+GhostSense.Direction(cam.transform,ghost.transform.position));
        }
        void Capture()
        {
            if(huntCamera&&huntCamera.TryCapture(out var photo)&&photo!=null)
                Say($"عکس ثبت شد: {photo.displayName} | کیفیت {(photo.quality*100f):0}% | ارزش {photo.estimatedValue}");
            else Say("روحی در مرکز تصویر نیست یا هنوز آماده ثبت نیست.");
        }
        void UseTool(){if(tools)Say(tools.UseEquippedTool());}
        void Summon(){if(board)Say(board.Summon());}
        void Equip(string tool){PlayerProgress.Instance?.Equip(tool);Say("ابزار انتخاب شد: "+tool);}
    }
}