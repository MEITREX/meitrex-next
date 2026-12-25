import type { useStudentChaptersQuery } from "@/__generated__/useStudentChaptersQuery.graphql";
import { sortChapters } from "@/components/courses/shared/chapters";
import { graphql, useLazyLoadQuery } from "react-relay";

/**
 * Chapters, progress and suggestions of a course. Shows what is known at once
 * and loads it again, because the student may just have finished a content.
 */
export function useStudentChapters(courseId: string) {
  const { coursesByIds } = useLazyLoadQuery<useStudentChaptersQuery>(
    graphql`
      query useStudentChaptersQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          suggestions(amount: 4) {
            content {
              id
            }
            ...NextUpFragment
            ...SuggestionFragment
          }
          dailyQuests {
            id
            rewardMultiplier
            quests {
              completed
              completedCount
              courseId
              description
              id
              name
              requiredCount
              rewardPoints
              trackingEndTime
              trackingStartTime
              userId
            }
          }
          chapters {
            elements {
              id
              title
              number
              startDate
              suggestedStartDate
              suggestedEndDate
              userProgress {
                completedContents
                totalContents
              }
              ...StudentChapterFragment
            }
          }
        }
      }
    `,
    { courseId },
    { fetchPolicy: "store-and-network" },
  );
  const [course] = coursesByIds;

  return {
    suggestions: course.suggestions.filter(({ content }) => content != null),
    dailyQuests: course.dailyQuests,
    chapters: sortChapters(course.chapters.elements),
  };
}

export type StudentChapters = ReturnType<typeof useStudentChapters>;
