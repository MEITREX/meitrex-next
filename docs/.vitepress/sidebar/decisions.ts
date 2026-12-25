import type { SidebarSection } from "../sidebar";

// Links start with the section's folder. A group can hold groups.
export const decisions: SidebarSection = [
  { text: "Decisions", items: [{ text: "All records", link: "/decisions/" }] },
  {
    text: "Before the modernisation",
    collapsed: true,
    items: [
      { text: "0001 TypeScript, React and Next.js", link: "/decisions/0001-frontend-technologies" },
      { text: "0002 Everything about contents in one place", link: "/decisions/0002-content-service" },
      { text: "0003 Testing the frontend mainly by hand", link: "/decisions/0003-frontend-testing" },
      { text: "0004 Java, Spring Boot, Dapr, Keycloak and GraphQL", link: "/decisions/0004-backend-technologies" },
      { text: "0005 PostgreSQL and an object storage", link: "/decisions/0005-databases" },
      { text: "0006 All game elements in one service", link: "/decisions/0006-gamification-service" },
      { text: "0007 Events create notifications", link: "/decisions/0007-notification-service" },
      { text: "0008 Settings of users in one place", link: "/decisions/0008-user-settings" },
    ],
  },
  {
    text: "The modernisation",
    items: [
      { text: "0009 A new start without migration of data", link: "/decisions/0009-new-start" },
      { text: "0010 One modular core instead of microservices", link: "/decisions/0010-modular-core" },
      { text: "0011 Kotlin, Spring Boot 4 and Java 25", link: "/decisions/0011-kotlin-spring-java" },
      { text: "0012 One PostgreSQL with a schema per module", link: "/decisions/0012-one-postgresql" },
      { text: "0013 RustFS instead of MinIO", link: "/decisions/0013-rustfs" },
      { text: "0014 Own git server and automatic grading", link: "/decisions/0014-own-git-server" },
      { text: "0015 EduIDE as an option of the deployment", link: "/decisions/0015-eduide" },
      { text: "0016 No connection to the Tutor Management System", link: "/decisions/0016-no-tutor-management-system" },
      { text: "0017 One interface for all AI models", link: "/decisions/0017-model-access" },
      { text: "0018 Python only for document processing", link: "/decisions/0018-python-document-processing" },
      { text: "0019 Citations that are checked", link: "/decisions/0019-checked-citations" },
      { text: "0020 Office files shown in the browser without conversion", link: "/decisions/0020-office-files" },
      { text: "0021 A single-page application with Vite instead of Next.js", link: "/decisions/0021-single-page-application" },
      { text: "0022 Design direction D: the known MEITREX, cleaned up", link: "/decisions/0022-design-direction" },
      { text: "0023 Settings on three levels", link: "/decisions/0023-settings-levels" },
      { text: "0024 The last administrator of a course can't leave", link: "/decisions/0024-last-administrator" },
      { text: "0025 Anonymous forum posts earn no points", link: "/decisions/0025-anonymous-posts" },
      { text: "0026 Tutors grade submissions and see members", link: "/decisions/0026-tutor-rights" },
    ],
  },
];
