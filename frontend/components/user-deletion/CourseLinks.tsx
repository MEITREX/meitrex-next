import { Link } from "@/src/navigation";

/** Leads to the members of each course, where others can become administrators. */
export function CourseLinks({
  courses,
}: {
  courses: readonly { readonly id: string; readonly title: string }[];
}) {
  return (
    <ul className="list-disc pl-6">
      {courses.map(({ id, title }) => (
        <li key={id} className="wide:py-0.5">
          <Link
            href={`/courses/${id}/members`}
            className="underline wrap-anywhere max-wide:inline-block max-wide:py-2.5"
          >
            {title}
          </Link>
        </li>
      ))}
    </ul>
  );
}
