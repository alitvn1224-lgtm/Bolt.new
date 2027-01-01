using System.Collections.Generic;
using UnityEngine;
using UnityEngine.UI;

namespace GhostHunt
{
    /// <summary>Shapes Persian text and uses an installed Arabic-capable system font when available.</summary>
    public static class FaText
    {
        static Font font;
        public static Font Font
        {
            get
            {
                if (font) return font;
                font = Resources.Load<Font>("Fonts/GhostHuntFa");
                if (!font)
                {
                    try { font = Font.CreateDynamicFontFromOSFont(
                        new[] { "Noto Naskh Arabic UI", "Noto Sans Arabic", "Noto Naskh Arabic", "sans-serif" }, 48); }
                    catch { font = null; }
                }
                if (!font) font = Resources.GetBuiltinResource<Font>("LegacyRuntime.ttf");
                return font;
            }
        }
        public static void Set(Text target, string logical)
        {
            if (!target) return;
            target.font = Font;
            target.horizontalOverflow = HorizontalWrapMode.Overflow;
            target.verticalOverflow = VerticalWrapMode.Overflow;
            float maxWidth = target.rectTransform.rect.width;
            var lines = new List<string>();
            foreach (var paragraph in PersianShaper.ToPersianDigits(logical ?? "").Split('\n'))
            {
                string line = "";
                foreach (var word in paragraph.Split(' '))
                {
                    string candidate = line.Length == 0 ? word : line + " " + word;
                    if (line.Length > 0 && maxWidth > 0f && Width(target, PersianShaper.Shape(candidate)) > maxWidth)
                    {
                        lines.Add(PersianShaper.Shape(line));
                        line = word;
                    }
                    else line = candidate;
                }
                lines.Add(PersianShaper.Shape(line));
            }
            target.text = string.Join("\n", lines);
        }
        static float Width(Text t, string s)
        {
            if (!t.font) return s.Length * t.fontSize * 0.55f;
            t.font.RequestCharactersInTexture(s, t.fontSize, t.fontStyle);
            float width = 0f;
            foreach (var c in s)
                if (t.font.GetCharacterInfo(c, out var info, t.fontSize, t.fontStyle)) width += info.advance;
            return width;
        }
    }
}