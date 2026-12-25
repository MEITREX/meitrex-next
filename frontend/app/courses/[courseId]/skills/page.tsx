import type { pageCourseSkillsQuery } from "@/__generated__/pageCourseSkillsQuery.graphql";
import { SkillBadge } from "@/components/courses/shared/SkillBadge";
import { StudentOnly } from "@/components/courses/shared/StudentOnly";
import { Card } from "@/components/ui/Card";
import { EmptyState } from "@/components/ui/EmptyState";
import { orderBy } from "lodash-es";
import { useParams } from "@/src/navigation";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function CourseSkillsPage() {
  return (
    <StudentOnly title="Skills">
      <Skills />
    </StudentOnly>
  );
}

/** Levels of Bloom's taxonomy, from easy to hard. */
const bloomLevels = [
  { key: "remember", label: "Remember" },
  { key: "understand", label: "Understand" },
  { key: "apply", label: "Apply" },
  { key: "analyze", label: "Analyze" },
  { key: "evaluate", label: "Evaluate" },
  { key: "create", label: "Create" },
] as const;

function Skills() {
  const { courseId } = useParams<{ courseId: string }>();
  const { coursesByIds } = useLazyLoadQuery<pageCourseSkillsQuery>(
    graphql`
      query pageCourseSkillsQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          skills {
            id
            skillName
            skillCategory
            skillLevels {
              remember {
                value
              }
              understand {
                value
              }
              apply {
                value
              }
              analyze {
                value
              }
              evaluate {
                value
              }
              create {
                value
              }
            }
          }
        }
      }
    `,
    { courseId },
    { fetchPolicy: "store-and-network" },
  );
  const skills = orderBy(
    coursesByIds[0].skills.map(({ skillLevels, ...skill }) => ({
      ...skill,
      levels: bloomLevels.flatMap(({ key, label }) => {
        const value = (skillLevels?.[key]?.value ?? 0) * 100;
        return value > 0 ? [{ label, value }] : [];
      }),
    })),
    ["skillCategory", "skillName"],
  ).filter(({ levels }) => levels.length > 0);

  return (
    <div className="flex flex-col gap-4">
      <div>
        <h2 className="text-[19px]/6 font-medium">Skills</h2>
        <p className="max-w-prose text-fg-muted">
          How well you know each skill, by level of Bloom&apos;s taxonomy. Your
          answers in quizzes and flashcards change these values. Only skills
          that you have already worked on are listed.
        </p>
      </div>
      {skills.length === 0 ? (
        <EmptyState title="No skills yet">
          Finish a quiz or a flashcard set to see how well you know its skills.
        </EmptyState>
      ) : (
        <ul className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,320px),1fr))] gap-3">
          {skills.map(({ id, skillName, skillCategory, levels }) => (
            <Card as="li" key={id}>
              <h3 className="font-medium wrap-anywhere">{skillName}</h3>
              <p className="mb-3 text-[13px]/[18px] text-fg-muted wrap-anywhere">
                {skillCategory}
              </p>
              <ul className="flex flex-wrap gap-x-4 gap-y-3">
                {levels.map(({ label, value }) => {
                  const rank = rankOf(value);
                  return (
                    <li
                      key={label}
                      className="flex w-20 flex-col items-center text-center"
                    >
                      <SkillBadge value={value} colour={rank.colour} />
                      <span className="mt-1 text-sm/5">{label}</span>
                      <span className="text-[13px]/[18px] text-fg-muted">
                        {rank.name}
                      </span>
                    </li>
                  );
                })}
              </ul>
            </Card>
          ))}
        </ul>
      )}
    </div>
  );
}

function rankOf(value: number) {
  if (value < 50) return { name: "Basic", colour: "var(--mx-fg-muted)" };
  if (value < 65) return { name: "Iron", colour: "#8b93a1" };
  if (value < 75) return { name: "Bronze", colour: "#b0714f" };
  if (value < 85) return { name: "Gold", colour: "#c79a1f" };
  return { name: "Emerald", colour: "#059669" };
}
