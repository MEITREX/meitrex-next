import type { SidebarSection } from "../sidebar";

// Links start with the section's folder. A group can hold groups.
export const concepts: SidebarSection = [
  {
    text: "Concepts",
    items: [
      { text: "Overview", link: "/concepts/" },
      { text: "Domain model", link: "/concepts/domain-model" },
    ],
  },
  {
    text: "Learning",
    items: [
      { text: "Course structure", link: "/concepts/course-structure" },
      { text: "Progress", link: "/concepts/progress" },
      { text: "Spaced repetition", link: "/concepts/spaced-repetition" },
      { text: "Suggestions", link: "/concepts/suggestions" },
      { text: "Skills and Bloom's taxonomy", link: "/concepts/skills" },
      { text: "Reward scores", link: "/concepts/reward-scores" },
      { text: "Reward scores: examples", link: "/concepts/reward-score-examples" },
    ],
  },
  {
    text: "Gamification",
    items: [
      { text: "Overview", link: "/concepts/gamification" },
      { text: "Experience points and levels", link: "/concepts/experience" },
      { text: "Achievements and quests", link: "/concepts/achievements-quests" },
      { text: "Items and lottery", link: "/concepts/items" },
      { text: "Leaderboards", link: "/concepts/leaderboards" },
      { text: "Player types", link: "/concepts/player-types" },
      { text: "How gamification adapts", link: "/concepts/adaptation" },
    ],
  },
  {
    text: "AI",
    items: [
      { text: "Evaluation of UML diagrams", link: "/concepts/uml-evaluation" },
      { text: "Answers of the tutor", link: "/concepts/tutor-answers" },
    ],
  },
  {
    text: "Data",
    items: [{ text: "Deleted data", link: "/concepts/deletion" }],
  },
];
