using System.Collections.Generic;
using UnityEngine;
using UnityEngine.UI;

namespace GhostHunt
{
    /// <summary>
    /// Writes Persian into a legacy Text: wraps in logical order first, then shapes each
    /// line, so wrapped lines do not come out bottom-to-top.
    /// </summary>
    public static class FaText
    {
        static Font font;

        public static Font Font
        {
            get
            {
                if (!font) font = Resources.Load<Font>("Fonts/GhostHuntFa");
                if (!font) font = Resources.GetBuiltinResource<Font>("LegacyRuntime.ttf");
                return font;
            }
        }

        public static void Set(Text target, string logical)
        {
            if (!target) return;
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
            t.font.RequestCharactersInTexture(s, t.fontSize, t.fontStyle);
            float width = 0f;
            foreach (var c in s)
                if (t.font.GetCharacterInfo(c, out var info, t.fontSize, t.fontStyle))
                    width += info.advance;
            return width;
        }
    }
}