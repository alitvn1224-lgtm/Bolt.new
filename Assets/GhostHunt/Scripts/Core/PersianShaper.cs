using System.Collections.Generic;
using System.Text;
namespace GhostHunt
{
    public static class PersianShaper
    {
        static readonly Dictionary<char,char[]> Forms = new Dictionary<char,char[]> {
            {'\u0621',new[]{'\uFE80','\0','\0','\0'}},{'\u0622',new[]{'\uFE81','\uFE82','\0','\0'}},
            {'\u0623',new[]{'\uFE83','\uFE84','\0','\0'}},{'\u0624',new[]{'\uFE85','\uFE86','\0','\0'}},
            {'\u0625',new[]{'\uFE87','\uFE88','\0','\0'}},{'\u0626',new[]{'\uFE89','\uFE8A','\uFE8B','\uFE8C'}},
            {'\u0627',new[]{'\uFE8D','\uFE8E','\0','\0'}},{'\u0628',new[]{'\uFE8F','\uFE90','\uFE91','\uFE92'}},
            {'\u0629',new[]{'\uFE93','\uFE94','\0','\0'}},{'\u062A',new[]{'\uFE95','\uFE96','\uFE97','\uFE98'}},
            {'\u062B',new[]{'\uFE99','\uFE9A','\uFE9B','\uFE9C'}},{'\u062C',new[]{'\uFE9D','\uFE9E','\uFE9F','\uFEA0'}},
            {'\u062D',new[]{'\uFEA1','\uFEA2','\uFEA3','\uFEA4'}},{'\u062E',new[]{'\uFEA5','\uFEA6','\uFEA7','\uFEA8'}},
            {'\u062F',new[]{'\uFEA9','\uFEAA','\0','\0'}},{'\u0630',new[]{'\uFEAB','\uFEAC','\0','\0'}},
            {'\u0631',new[]{'\uFEAD','\uFEAE','\0','\0'}},{'\u0632',new[]{'\uFEAF','\uFEB0','\0','\0'}},
            {'\u0633',new[]{'\uFEB1','\uFEB2','\uFEB3','\uFEB4'}},{'\u0634',new[]{'\uFEB5','\uFEB6','\uFEB7','\uFEB8'}},
            {'\u0635',new[]{'\uFEB9','\uFEBA','\uFEBB','\uFEBC'}},{'\u0636',new[]{'\uFEBD','\uFEBE','\uFEBF','\uFEC0'}},
            {'\u0637',new[]{'\uFEC1','\uFEC2','\uFEC3','\uFEC4'}},{'\u0638',new[]{'\uFEC5','\uFEC6','\uFEC7','\uFEC8'}},
            {'\u0639',new[]{'\uFEC9','\uFECA','\uFECB','\uFECC'}},{'\u063A',new[]{'\uFECD','\uFECE','\uFECF','\uFED0'}},
            {'\u0641',new[]{'\uFED1','\uFED2','\uFED3','\uFED4'}},{'\u0642',new[]{'\uFED5','\uFED6','\uFED7','\uFED8'}},
            {'\u0643',new[]{'\uFED9','\uFEDA','\uFEDB','\uFEDC'}},{'\u0644',new[]{'\uFEDD','\uFEDE','\uFEDF','\uFEE0'}},
            {'\u0645',new[]{'\uFEE1','\uFEE2','\uFEE3','\uFEE4'}},{'\u0646',new[]{'\uFEE5','\uFEE6','\uFEE7','\uFEE8'}},
            {'\u0647',new[]{'\uFEE9','\uFEEA','\uFEEB','\uFEEC'}},{'\u0648',new[]{'\uFEED','\uFEEE','\0','\0'}},
            {'\u0649',new[]{'\uFEEF','\uFEF0','\uFBE8','\uFBE9'}},{'\u064A',new[]{'\uFEF1','\uFEF2','\uFEF3','\uFEF4'}},
            {'\u067E',new[]{'\uFB56','\uFB57','\uFB58','\uFB59'}},{'\u0686',new[]{'\uFB7A','\uFB7B','\uFB7C','\uFB7D'}},
            {'\u0698',new[]{'\uFB8A','\uFB8B','\0','\0'}},{'\u06A9',new[]{'\uFB8E','\uFB8F','\uFB90','\uFB91'}},
            {'\u06AF',new[]{'\uFB92','\uFB93','\uFB94','\uFB95'}},{'\u06CC',new[]{'\uFBFC','\uFBFD','\uFBFE','\uFBFF'}},
            {'\u06C0',new[]{'\uFBA4','\uFBA5','\0','\0'}}
        };
        static readonly Dictionary<char,char[]> LamAlef = new Dictionary<char,char[]> {
            {'\u0622',new[]{'\uFEF5','\uFEF6'}},{'\u0623',new[]{'\uFEF7','\uFEF8'}},
            {'\u0625',new[]{'\uFEF9','\uFEFA'}},{'\u0627',new[]{'\uFEFB','\uFEFC'}}
        };
        const char Zwnj='\u200C', Lam='\u0644';
        public static string Shape(string line)
        {
            if(string.IsNullOrEmpty(line)) return "";
            return Reorder(Join(line.Replace('\u06C0','\u0647')));
        }
        static bool IsMark(char c)=>(c>='\u064B'&&c<='\u065F')||c=='\u0670';
        static int Neighbor(string s,int i,int step)
        {
            for(int j=i+step;j>=0&&j<s.Length;j+=step) if(!IsMark(s[j])) return j;
            return -1;
        }
        static bool JoinsNext(char c)=>Forms.TryGetValue(c,out var f)&&f[2]!='\0';
        static bool JoinsPrevious(char c)=>Forms.TryGetValue(c,out var f)&&f[1]!='\0';
        static List<string> Join(string s)
        {
            var clusters=new List<string>();
            for(int i=0;i<s.Length;i++)
            {
                char c=s[i]; if(c==Zwnj) continue;
                if(IsMark(c)&&clusters.Count>0){clusters[clusters.Count-1]+=c;continue;}
                if(!Forms.TryGetValue(c,out var forms)){clusters.Add(c.ToString());continue;}
                int p=Neighbor(s,i,-1), n=Neighbor(s,i,1);
                bool prev=p>=0&&JoinsNext(s[p])&&forms[1]!='\0';
                if(c==Lam&&n>=0&&LamAlef.TryGetValue(s[n],out var lig))
                {
                    var cluster=lig[prev?1:0].ToString();
                    for(int m=i+1;m<n;m++) cluster+=s[m];
                    clusters.Add(cluster); i=n; continue;
                }
                bool next=n>=0&&forms[2]!='\0'&&JoinsPrevious(s[n]);
                int form=prev?(next?3:1):(next?2:0);
                clusters.Add(forms[form].ToString());
            }
            return clusters;
        }
        static bool IsDigit(char c)=>(c>='0'&&c<='9')||(c>='\u06F0'&&c<='\u06F9');
        static bool IsLtr(char c)=>IsDigit(c)||(c>='A'&&c<='Z')||(c>='a'&&c<='z');
        static string Reorder(List<string> clusters)
        {
            var result=new StringBuilder(); int i=clusters.Count-1;
            while(i>=0)
            {
                char c=clusters[i][0];
                if(!IsLtr(c)){result.Append(Mirror(clusters[i]));i--;continue;}
                int start=i;
                while(start>0)
                {
                    char d=clusters[start-1][0];
                    if(IsLtr(d)) start--;
                    else if(IsConnector(d)&&start>1&&IsLtr(clusters[start-2][0])) start-=2;
                    else break;
                }
                for(int j=start;j<=i;j++) result.Append(clusters[j]);
                i=start-1;
            }
            return result.ToString();
        }
        static bool IsConnector(char c)=>c==' '||c=='.'||c==','||c=='/'||c=='-'||c==':'||c=='\u066B';
        static string Mirror(string c)
        {
            switch(c){case "(":return ")";case ")":return "(";case "\u00AB":return "\u00BB";case "\u00BB":return "\u00AB";default:return c;}
        }
        public static string ToPersianDigits(string s)
        {
            var b=new StringBuilder(s);
            for(int i=0;i<b.Length;i++) if(b[i]>='0'&&b[i]<='9') b[i]=(char)('\u06F0'+(b[i]-'0'));
            return b.ToString();
        }
    }
}