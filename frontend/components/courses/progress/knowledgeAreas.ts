import type { pageLearningProgressQuery$data } from "@/__generated__/pageLearningProgressQuery.graphql";
import { isPast } from "@/components/courses/shared/dates";
import { groupBy, maxBy, meanBy, orderBy } from "lodash-es";

type Course = pageLearningProgressQuery$data["coursesByIds"][number];
type Suggestion = Course["suggestions"][number];

export type Task = { suggestion: Suggestion; isUrgent: boolean };

export type Progress = {
  name: string;
  /** Tells apart skills of the same name in two areas. */
  key: string;
  /** In percent. */
  value: number;
  /** Mean of everybody who started, null if too few people did. */
  average: number | null;
  participants: number;
  /** No chapter that trains it has started. */
  isLocked: boolean;
  tasks: Task[];
};

export type Area = Progress & { skills: Progress[] };

/** Progress and open tasks by knowledge area, the best known first. */
export function knowledgeAreas(course: Course): Area[] {
  const chapters = course.chapters.elements;
  const lateChapterIds = new Set(
    chapters
      .filter(({ suggestedEndDate, endDate }) =>
        isPast(suggestedEndDate ?? endDate),
      )
      .map(({ id }) => id),
  );
  const tasks = course.suggestions
    .filter(({ content }) => content != null)
    .map((suggestion) => ({
      suggestion,
      isUrgent: lateChapterIds.has(suggestion.content.metadata.chapterId),
    }));

  type Skill = { readonly skillName: string; readonly skillCategory: string };
  const about = (matches: (skill: Skill) => boolean) => ({
    isLocked: !chapters.some(
      ({ startDate, skills }) =>
        isPast(startDate) && skills.some((skill) => skill && matches(skill)),
    ),
    tasks: tasks.filter(({ suggestion }) =>
      suggestion.content.items?.some(({ associatedSkills }) =>
        associatedSkills.some(matches),
      ),
    ),
  });

  const areas = Object.entries(
    groupBy(course.skills, ({ skillCategory }) => skillCategory),
  ).map(([category, inCategory]): Area => {
    // Several entries can have the same name; they count as one skill.
    const skills = Object.entries(
      groupBy(inCategory, ({ skillName }) => skillName),
    ).map(([name, entries]): Progress => {
      const known = entries.filter(
        ({ skillAllUsersStats }) => skillAllUsersStats.participantCount > 0,
      );
      return {
        name,
        key: `${category}_${name}`,
        value: meanBy(entries, (x) => x.skillValue.skillValue) * 100,
        average:
          known.length > 0
            ? meanBy(
                known,
                ({ skillAllUsersStats: { skillValueSum, participantCount } }) =>
                  skillValueSum / participantCount,
              ) * 100
            : null,
        participants: Math.max(
          0,
          ...known.map((x) => x.skillAllUsersStats.participantCount),
        ),
        ...about((x) => x.skillName === name && x.skillCategory === category),
      };
    });
    const known = skills.filter(({ average }) => average !== null);
    return {
      name: category,
      key: category,
      value: meanBy(skills, ({ value }) => value),
      average:
        known.length > 0 ? meanBy(known, ({ average }) => average!) : null,
      participants:
        maxBy(known, ({ participants }) => participants)?.participants ?? 0,
      ...about((x) => x.skillCategory === category),
      skills: orderBy(skills, ["value", "name"], ["desc", "asc"]),
    };
  });
  return orderBy(areas, ["value", "name"], ["desc", "asc"]);
}
