import type { SidebarSection } from "../sidebar";

export const operations: SidebarSection = [
  {
    text: "Operations",
    items: [
      { text: "Overview", link: "/operations/" },
      { text: "Docker Compose", link: "/operations/compose" },
      { text: "Kubernetes", link: "/operations/kubernetes" },
      { text: "EduIDE", link: "/operations/eduide" },
    ],
  },
  {
    text: "Look up",
    items: [
      { text: "Environment variables", link: "/reference/environment" },
      { text: "Settings", link: "/reference/settings" },
    ],
  },
];
