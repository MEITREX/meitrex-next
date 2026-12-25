import { ContentLink } from "@/components/content-link/ContentLink";
import { ActionMenu } from "@/components/courses/shared/ActionMenu";
import { ChapterSection } from "@/components/courses/shared/ChapterItem";
import { ContentGrid } from "@/components/courses/shared/StageItem";
import { PlaylistAdd } from "@mui/icons-material";
import { useState } from "react";
import { CreateContentButton } from "./CreateContentButton";
import { MoveContentDialog } from "./MoveContentDialog";
import {
  type Chapter,
  type ChapterContent,
  chapterStages,
  contentName,
} from "./stages";

/** Contents of a chapter that are in no stage, and a way to create some. */
export function OtherContents({
  canEdit,
  chapter,
}: {
  canEdit: boolean;
  chapter: Chapter;
}) {
  const [added, setAdded] = useState<ChapterContent | null>(null);
  const stages = chapterStages(chapter);
  const inStages = new Set(
    stages.flatMap(({ required, optional }) => [...required, ...optional]),
  );
  const contents = chapter.contents.filter(({ id }) => !inStages.has(id));
  if (contents.length === 0 && !canEdit) return null;

  return (
    <ChapterSection title="Other contents">
      {contents.length === 0 ? (
        <p className="text-fg-muted">
          {chapter.contents.length === 0
            ? "This chapter has no contents yet."
            : "All contents of this chapter are in a stage."}
        </p>
      ) : (
        <ContentGrid>
          {contents.map((content) => (
            <ContentLink
              key={content.id}
              courseId={chapter.course.id}
              _content={content}
              menu={
                canEdit &&
                stages.length > 0 && (
                  <ActionMenu
                    label={`Actions for ${contentName(content)}`}
                    actions={[
                      {
                        label: "Add to a stage",
                        icon: <PlaylistAdd />,
                        onClick: () => setAdded(content),
                      },
                    ]}
                  />
                )
              }
            />
          ))}
        </ContentGrid>
      )}
      {canEdit && (
        <div>
          <CreateContentButton _chapter={chapter} />
        </div>
      )}
      {added && (
        <MoveContentDialog
          chapter={chapter}
          content={added}
          onClose={() => setAdded(null)}
        />
      )}
    </ChapterSection>
  );
}
