import type { SidebarSection } from "../sidebar";

const module = (name: string) => ({ text: name, link: `/development/modules/${name}` });

export const development: SidebarSection = [
  {
    text: "Development",
    items: [
      { text: "Overview", link: "/development/" },
      { text: "Set up", link: "/development/setup" },
      { text: "Architecture", link: "/development/architecture" },
      { text: "How things travel", link: "/development/flows" },
      { text: "Contribute", link: "/development/contributing" },
    ],
  },
  {
    text: "How to",
    items: [
      { text: "Add a feature", link: "/development/adding-a-feature" },
      { text: "Add a module", link: "/development/adding-a-module" },
      { text: "Testing", link: "/development/testing" },
    ],
  },
  {
    text: "Backend",
    items: [
      { text: "Rules", link: "/development/backend" },
      { text: "GraphQL", link: "/development/graphql" },
      { text: "Permissions", link: "/development/permissions" },
      { text: "Events", link: "/development/events" },
      { text: "Deletion", link: "/development/deletion" },
      {
        text: "Modules",
        link: "/development/modules/",
        collapsed: true,
        items: ["platform", "user", "course", "content", "media", "quiz", "flashcard", "assignment", "programming", "skilllevel", "reward", "gamification", "notification", "ai"].map(module),
      },
    ],
  },
  {
    text: "Other parts",
    items: [
      { text: "Frontend", link: "/development/frontend" },
      { text: "UI guide", link: "/development/ui-guide" },
      { text: "Document processing", link: "/development/docproc" },
    ],
  },
];
