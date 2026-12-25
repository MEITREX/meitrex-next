import type { ReactNode } from "react";
import { CourseDescription } from "./CourseDescription";

/** Description below the overview on phones, where the chapters come first. */
export function AboutCourse({
  text,
  children,
}: {
  text: string;
  children?: ReactNode;
}) {
  if (!text.trim() && !children) return null;
  return (
    <section className="mt-8">
      <h2 className="mb-2 text-[19px]/6 font-medium">About this course</h2>
      <CourseDescription text={text} />
      {children}
    </section>
  );
}
