import type { SidebarSection } from "../sidebar";

// Links start with the section's folder. A group can hold groups.
export const guide: SidebarSection = [
  { text: "User manual", link: "/guide/" },
  {
    text: "For students",
    collapsed: false,
    items: [
      { text: "First steps", link: "/guide/student/getting-started" },
      { text: "Courses", link: "/guide/student/courses" },
      { text: "Chapters and stages", link: "/guide/student/chapters" },
      { text: "Quizzes", link: "/guide/student/quizzes" },
      { text: "Flashcards", link: "/guide/student/flashcards" },
      { text: "Videos and documents", link: "/guide/student/media" },
      { text: "Exercise sheets and tests", link: "/guide/student/exercise-sheets" },
      { text: "Submissions", link: "/guide/student/submissions" },
      { text: "UML exercises", link: "/guide/student/uml" },
      { text: "Programming exercises", link: "/guide/student/programming" },
      { text: "The tutor", link: "/guide/student/tutor" },
      { text: "Forum", link: "/guide/student/forum" },
      { text: "Skills and scores", link: "/guide/student/skills-and-scores" },
      { text: "Points and games", link: "/guide/student/gamification" },
      { text: "Settings and profile", link: "/guide/student/settings" },
    ],
  },
  {
    text: "For lecturers",
    collapsed: false,
    items: [
      { text: "Create a course", link: "/guide/lecturer/create-course" },
      { text: "Build the learning path", link: "/guide/lecturer/learning-path" },
      { text: "Create contents", link: "/guide/lecturer/contents" },
      { text: "Upload material", link: "/guide/lecturer/material" },
      { text: "Quizzes", link: "/guide/lecturer/quizzes" },
      { text: "Flashcards", link: "/guide/lecturer/flashcards" },
      { text: "Exercise sheets and tests", link: "/guide/lecturer/exercise-sheets" },
      { text: "Submissions", link: "/guide/lecturer/submissions" },
      { text: "UML exercises", link: "/guide/lecturer/uml" },
      {
        text: "Programming exercises",
        link: "/guide/lecturer/programming",
        items: [{ text: "Tests and results", link: "/guide/lecturer/programming-results" }],
      },
      { text: "Members and roles", link: "/guide/lecturer/members" },
      { text: "Look after the forum", link: "/guide/lecturer/forum" },
      { text: "Course settings", link: "/guide/lecturer/course-settings" },
      { text: "Before the semester starts", link: "/guide/lecturer/checklist" },
    ],
  },
  { text: "For tutors", link: "/guide/tutor" },
  {
    text: "For administrators",
    collapsed: false,
    items: [
      { text: "Users and roles", link: "/guide/administrator/users-and-roles" },
      { text: "Settings of the installation", link: "/guide/administrator/settings" },
      { text: "Choose the game elements", link: "/guide/administrator/gamification" },
      { text: "AI", link: "/guide/administrator/ai" },
      { text: "Programming exercises", link: "/guide/administrator/programming" },
    ],
  },
];
