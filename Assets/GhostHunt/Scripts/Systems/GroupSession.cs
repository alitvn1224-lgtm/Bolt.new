using System;
using System.Collections.Generic;
using UnityEngine;

namespace GhostHunt
{
    [Serializable]
    public class GroupMember
    {
        public int seat;
        public string name;
    }

    public sealed class GroupSession : MonoBehaviour
    {
        public static GroupSession Instance { get; private set; }

        public int PlannedCount { get; private set; }
        public bool BoardLocked { get; private set; }
        public int SessionScore { get; private set; }
        public int SessionCaptures { get; private set; }

        readonly List<GroupMember> members = new List<GroupMember>();
        public IReadOnlyList<GroupMember> Members => members;

        public event Action Changed;

        void Awake()
        {
            if (Instance != null && Instance != this) { Destroy(gameObject); return; }
            Instance = this;
        }

        public void BeginSetup(int count)
        {
            PlannedCount = Mathf.Clamp(count, 2, 6);
            members.Clear();
            BoardLocked = false;
            SessionScore = 0;
            SessionCaptures = 0;
            Changed?.Invoke();
        }

        public bool RegisterName(string name)
        {
            if (members.Count >= PlannedCount) return false;
            name = string.IsNullOrWhiteSpace(name) ? ("بازیکن " + (members.Count + 1)) : name.Trim();
            members.Add(new GroupMember { seat = members.Count + 1, name = name });
            Changed?.Invoke();
            return true;
        }

        public bool IsRosterComplete => members.Count >= PlannedCount && PlannedCount > 0;

        public bool LockBoard()
        {
            if (!IsRosterComplete) return false;
            BoardLocked = true;
            Changed?.Invoke();
            return true;
        }

        public void AddCaptureScore(int points)
        {
            SessionCaptures++;
            SessionScore += Mathf.Max(0, points);
            Changed?.Invoke();
        }

        public void AddBoardEvidence(int points = 8)
        {
            SessionScore += points;
            Changed?.Invoke();
        }

        public void EndAndSave()
        {
            if (!BoardLocked) return;
            BoardLocked = false;
            PlayerProgress.Instance?.SaveGroupResult(SessionScore, SessionCaptures);
            PlayerProgress.Instance?.AddXp(SessionScore / 2);
            Changed?.Invoke();
        }

        public string RosterText()
        {
            if (members.Count == 0) return "هنوز کسی ثبت نشده.";
            var lines = new List<string>();
            for (int i = 0; i < members.Count; i++)
                lines.Add($"{members[i].seat}. {members[i].name}");
            return string.Join("\n", lines);
        }
    }
}