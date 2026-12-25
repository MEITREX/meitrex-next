import type { SidebarSection } from "../sidebar";
import { areaTitles } from "../reference/graphql.ts";

export const reference: SidebarSection = [
  {
    text: "Reference",
    items: [
      { text: "Overview", link: "/reference/" },
      { text: "Settings", link: "/reference/settings" },
      { text: "Environment variables", link: "/reference/environment" },
      { text: "Events", link: "/reference/events" },
    ],
  },
  {
    text: "GraphQL API",
    items: [
      { text: "All operations", link: "/reference/graphql/" },
      ...areaTitles().map(([area, title]) => ({ text: title, link: `/reference/graphql/${area}` })),
    ],
  },
];
