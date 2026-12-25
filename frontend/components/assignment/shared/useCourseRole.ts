import { useCourseData } from "@/components/courses/context/CourseDataContext";

function useHasRole(courseId: string, roles: readonly string[]) {
  const { currentUserInfo } = useCourseData();
  if (!("courseMemberships" in currentUserInfo)) return false;
  return (
    currentUserInfo.realmRoles.includes("SUPER_USER") ||
    currentUserInfo.courseMemberships.some(
      ({ course, role }) => course.id === courseId && roles.includes(role),
    )
  );
}

/** May change contents. Only known in the course layout of lecturers. */
export function useIsCourseAdministrator(courseId: string) {
  return useHasRole(courseId, ["ADMINISTRATOR"]);
}
