import { ChapterItems } from "@/components/courses/shared/ChapterItem";
import { chapterStatus } from "@/components/courses/shared/chapters";
import { useOpenChapters } from "@/components/courses/shared/useOpenChapters";
import { EmptyState } from "@/components/ui/EmptyState";
import { Button } from "@mui/material";
import { StudentChapter } from "./StudentChapter";
import type { StudentChapters } from "./useStudentChapters";

/** All chapters; the one to work on next is unfolded. */
export function StudentChapterList({
  courseId,
  data: { chapters, suggestions },
}: {
  courseId: string;
  data: StudentChapters;
}) {
  const current = chapters.find((chapter) =>
    ["behind", "current", "open"].includes(chapterStatus(chapter)),
  );
  const { openIds, setOpenIds, toggle } = useOpenChapters(current?.id);
  const allOpen = chapters.every(({ id }) => openIds.has(id));

  return (
    <section className="flex flex-col gap-3">
      <div className="flex min-h-tap flex-wrap items-center justify-between gap-2">
        <h2 className="text-[19px]/6 font-medium">Chapters</h2>
        {chapters.length > 1 && (
          <Button
            onClick={() =>
              setOpenIds(new Set(allOpen ? [] : chapters.map(({ id }) => id)))
            }
          >
            {allOpen ? "Close all" : "Open all"}
          </Button>
        )}
      </div>
      {chapters.length === 0 ? (
        <EmptyState title="No chapters yet">
          The chapters appear here as soon as your lecturers have added them.
        </EmptyState>
      ) : (
        <ChapterItems>
          {chapters.map((chapter, index) => (
            <StudentChapter
              key={chapter.id}
              courseId={courseId}
              index={index}
              isOpen={openIds.has(chapter.id)}
              onToggle={() => toggle(chapter.id)}
              nextContentId={suggestions[0]?.content.id}
              _chapter={chapter}
            />
          ))}
        </ChapterItems>
      )}
    </section>
  );
}
