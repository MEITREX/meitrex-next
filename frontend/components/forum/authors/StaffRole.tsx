import type { UserRoleInCourse } from "@/__generated__/ForumApiStaffQuery.graphql";

/** The role in the course, for those who teach it. */
export function StaffRole({ role }: { role: UserRoleInCourse | undefined }) {
  if (role !== "ADMINISTRATOR" && role !== "TUTOR") return null;
  return (
    <span className="flex-none rounded-control bg-primary-soft px-1.5 text-[12px]/5 font-medium whitespace-nowrap text-primary">
      {role === "TUTOR" ? "Tutor" : "Lecturer"}
    </span>
  );
}
