import type { UserRoleInCourse } from "@/__generated__/MembersPageQuery.graphql";

export const roleNames: Record<UserRoleInCourse, string> = {
  STUDENT: "Student",
  TUTOR: "Tutor",
  ADMINISTRATOR: "Administrator",
  "%future added value": "Unknown",
};

export const roles: UserRoleInCourse[] = ["STUDENT", "TUTOR", "ADMINISTRATOR"];
