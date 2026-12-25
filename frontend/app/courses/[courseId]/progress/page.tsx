import type { pageLearningProgressQuery } from "@/__generated__/pageLearningProgressQuery.graphql";
import { KnowledgeArea } from "@/components/courses/progress/KnowledgeArea";
import { knowledgeAreas } from "@/components/courses/progress/knowledgeAreas";
import { usePreviousProgress } from "@/components/courses/progress/usePreviousProgress";
import { StudentOnly } from "@/components/courses/shared/StudentOnly";
import { EmptyState } from "@/components/ui/EmptyState";
import { FormControlLabel, Switch } from "@mui/material";
import { useParams } from "@/src/navigation";
import { useMemo, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function LearningProgressPage() {
  return (
    <StudentOnly title="Learning progress">
      <LearningProgress />
    </StudentOnly>
  );
}

function LearningProgress() {
  const { courseId } = useParams<{ courseId: string }>();
  const { coursesByIds } = useLazyLoadQuery<pageLearningProgressQuery>(
    graphql`
      query pageLearningProgressQuery($id: UUID!) {
        coursesByIds(ids: [$id]) {
          id
          suggestions(amount: 100) {
            ...SuggestionFragment
            content {
              id
              ... on Assessment {
                items {
                  id
                  associatedSkills {
                    id
                    skillName
                    skillCategory
                  }
                }
              }
              metadata {
                chapterId
              }
            }
          }
          chapters {
            elements {
              id
              suggestedEndDate
              startDate
              endDate
              skills {
                id
                skillName
                skillCategory
              }
            }
          }
          skills {
            id
            skillName
            skillCategory
            skillValue {
              skillValue
            }
            skillAllUsersStats {
              participantCount
              skillValueSum
            }
          }
        }
      }
    `,
    { id: courseId },
    { fetchPolicy: "store-and-network" },
  );
  const course = coursesByIds[0];
  const areas = useMemo(() => knowledgeAreas(course), [course]);
  const previous = usePreviousProgress(courseId, areas);
  const [openArea, setOpenArea] = useState<string | null | undefined>();
  const [showsAverage, setShowsAverage] = useState(false);

  if (areas.length === 0) {
    return (
      <EmptyState title="No skills yet">
        Your progress appears here as soon as the contents of this course have
        skills.
      </EmptyState>
    );
  }

  // The first area is open until the student chooses another one.
  const openName = openArea === undefined ? areas[0].name : openArea;
  const hasAverage = areas.some(({ average }) => average !== null);

  return (
    <div className="flex flex-col gap-4">
      <div>
        <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-1">
          <h2 className="text-[19px]/6 font-medium">Knowledge areas</h2>
          {hasAverage && (
            <FormControlLabel
              control={
                <Switch
                  checked={showsAverage}
                  onChange={(_, checked) => setShowsAverage(checked)}
                />
              }
              label="Show course average"
              sx={{ mr: 0 }}
            />
          )}
        </div>
        <p className="max-w-prose text-fg-muted">
          A knowledge area groups skills that belong together. Open one to see
          its skills and the tasks that help you to improve them.
        </p>
      </div>
      {areas.map((area) => (
        <KnowledgeArea
          key={area.name}
          courseId={courseId}
          area={area}
          previous={previous}
          showsAverage={showsAverage}
          isOpen={area.name === openName}
          onToggle={() =>
            setOpenArea(area.name === openName ? null : area.name)
          }
        />
      ))}
    </div>
  );
}
