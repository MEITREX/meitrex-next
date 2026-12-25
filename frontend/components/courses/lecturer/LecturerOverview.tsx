import type { LecturerOverviewQuery } from "@/__generated__/LecturerOverviewQuery.graphql";
import { ChapterItems } from "@/components/courses/shared/ChapterItem";
import { sortChapters } from "@/components/courses/shared/chapters";
import { isPast } from "@/components/courses/shared/dates";
import { useCourseRights } from "@/components/courses/shared/useCourseRights";
import { useKeepFocus } from "@/components/courses/shared/useKeepFocus";
import { useOpenChapters } from "@/components/courses/shared/useOpenChapters";
import { EditCourseModal } from "@/components/EditCourseModal";
import { EmptyState } from "@/components/ui/EmptyState";
import { Add, EditOutlined } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { useParams } from "@/src/navigation";
import { useRef, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { ChapterDialog } from "./ChapterDialog";
import { LecturerChapter } from "./LecturerChapter";
import { useMoveChapter } from "./useMoveChapter";

export default function LecturerOverview() {
  const { courseId } = useParams<{ courseId: string }>();
  const { canEdit } = useCourseRights(courseId);
  const { coursesByIds } = useLazyLoadQuery<LecturerOverviewQuery>(
    graphql`
      query LecturerOverviewQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          startDate
          endDate
          published
          ...EditCourseModalFragment
          chapters {
            elements {
              id
              title
              description
              number
              startDate
              endDate
              suggestedStartDate
              suggestedEndDate
              ...LecturerChapterFragment
            }
          }
        }
      }
    `,
    { courseId },
    { fetchPolicy: "store-and-network" },
  );
  const course = coursesByIds[0];
  const chapters = sortChapters(course.chapters.elements);
  const [dialog, setDialog] = useState<"course" | "chapter" | null>(null);
  const [moveChapter, isMoving] = useMoveChapter(chapters);
  const { openIds, toggle } = useOpenChapters(
    // the chapter that is taught now
    chapters.findLast(
      ({ suggestedStartDate }) =>
        suggestedStartDate && isPast(suggestedStartDate),
    )?.id ?? chapters[0]?.id,
  );
  const addChapterButton = (
    <Button
      variant="contained"
      startIcon={<Add />}
      onClick={() => setDialog("chapter")}
    >
      Add chapter
    </Button>
  );

  const rootRef = useRef<HTMLDivElement>(null);
  useKeepFocus(rootRef);

  return (
    <div ref={rootRef} className="flex flex-col gap-4">
      {!course.published && (
        <Alert severity="info">
          This course is not published yet. Students can&apos;t see it.
          {canEdit && " Publish it with “Edit course”."}
        </Alert>
      )}
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-[19px]/6 font-medium">Chapters</h2>
        {canEdit && (
          <div className="flex flex-wrap gap-2">
            <Button
              color="inherit"
              variant="outlined"
              startIcon={<EditOutlined />}
              onClick={() => setDialog("course")}
            >
              Edit course
            </Button>
            {chapters.length > 0 && addChapterButton}
          </div>
        )}
      </div>
      {chapters.length === 0 ? (
        <EmptyState
          title="No chapters yet"
          action={canEdit && addChapterButton}
        >
          A chapter holds the contents for one topic or week.
        </EmptyState>
      ) : (
        <ChapterItems>
          {chapters.map((chapter, index) => (
            <LecturerChapter
              key={chapter.id}
              canEdit={canEdit}
              index={index}
              isOpen={openIds.has(chapter.id)}
              onToggle={() => toggle(chapter.id)}
              onMoveUp={
                index > 0 && !isMoving
                  ? () => moveChapter(index, index - 1)
                  : undefined
              }
              onMoveDown={
                index < chapters.length - 1 && !isMoving
                  ? () => moveChapter(index, index + 1)
                  : undefined
              }
              _chapter={chapter}
            />
          ))}
        </ChapterItems>
      )}
      {dialog === "course" && (
        <EditCourseModal
          open
          _course={course}
          onClose={() => setDialog(null)}
        />
      )}
      {dialog === "chapter" && (
        <ChapterDialog
          course={course}
          number={Math.max(0, ...chapters.map(({ number }) => number)) + 1}
          onClose={() => setDialog(null)}
        />
      )}
    </div>
  );
}
