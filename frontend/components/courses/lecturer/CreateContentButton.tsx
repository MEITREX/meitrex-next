import type { CreateContentButtonFragment$key } from "@/__generated__/CreateContentButtonFragment.graphql";
import type { CreateContentButtonMediaQuery } from "@/__generated__/CreateContentButtonMediaQuery.graphql";
import { AddFlashcardSetModal } from "@/components/AddFlashcardSetModal";
import { CreateAssignmentDialog } from "@/components/assignment/CreateAssignmentDialog";
import { MediaContentModal } from "@/components/MediaContentModal";
import { usePublicSettings } from "@/src/publicSettings";
import { QuizModal } from "@/components/QuizModal";
import { SubmissionExerciseModal } from "@/components/SubmissionExerciseModal";
import { AddUMLAssignmentModal } from "@/components/uml-assignment/AddUMLAssignmentModal";
import {
  AccountTreeOutlined,
  Add,
  AssignmentOutlined,
  PermMediaOutlined,
  QuizOutlined,
  StyleOutlined,
  Terminal,
  UploadFileOutlined,
} from "@mui/icons-material";
import {
  Button,
  ListItemIcon,
  ListItemText,
  Menu,
  MenuItem,
} from "@mui/material";
import { Link } from "@/src/navigation";
import { type ReactNode, Suspense, useState } from "react";
import { graphql, useFragment, useLazyLoadQuery } from "react-relay";
import type { StageInfo } from "./stages";

type Kind =
  "media" | "flashcards" | "quiz" | "submission" | "assignment" | "uml";

const kinds: { kind: Kind; label: string; icon: ReactNode }[] = [
  { kind: "media", label: "Media", icon: <PermMediaOutlined /> },
  { kind: "flashcards", label: "Flashcards", icon: <StyleOutlined /> },
  { kind: "quiz", label: "Quiz", icon: <QuizOutlined /> },
  {
    kind: "submission",
    label: "Submission",
    icon: <UploadFileOutlined />,
  },
  {
    kind: "assignment",
    label: "Exercise sheet or test",
    icon: <AssignmentOutlined />,
  },
  { kind: "uml", label: "UML exercise", icon: <AccountTreeOutlined /> },
];

/** Offers all kinds of contents that can be created in a chapter. */
export function CreateContentButton({
  stage,
  onCreate,
  _chapter,
}: {
  /** Programming exercises have a page of their own and go straight there. */
  stage?: StageInfo;
  /** A dialog for a new content opens. */
  onCreate?: () => void;
  _chapter: CreateContentButtonFragment$key;
}) {
  const chapter = useFragment(
    graphql`
      fragment CreateContentButtonFragment on Chapter {
        id
        course {
          id
        }
        ...AddFlashcardSetModalFragment
      }
    `,
    _chapter,
  );
  const courseId = chapter.course.id;
  const { isOn } = usePublicSettings(courseId);
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [created, setCreated] = useState<Kind | null>(null);
  const close = () => setCreated(null);

  const newExercise = new URLSearchParams({
    chapterId: chapter.id,
    ...(stage && { sectionId: stage.sectionId, stageId: stage.id }),
  });

  return (
    <>
      <Button
        variant="outlined"
        startIcon={<Add />}
        aria-haspopup="menu"
        aria-expanded={anchor !== null}
        onClick={(event) => setAnchor(event.currentTarget)}
      >
        Create content
      </Button>
      <Menu
        anchorEl={anchor}
        open={anchor !== null}
        onClose={() => setAnchor(null)}
      >
        {kinds.map(({ kind, label, icon }) => (
          <MenuItem
            key={kind}
            onClick={() => {
              setAnchor(null);
              setCreated(kind);
              onCreate?.();
            }}
          >
            <ListItemIcon>{icon}</ListItemIcon>
            <ListItemText>{label}</ListItemText>
          </MenuItem>
        ))}
        {isOn("programming.available") && (
          <MenuItem
            component={Link}
            href={`/courses/${courseId}/programming/new?${newExercise}`}
          >
            <ListItemIcon>
              <Terminal />
            </ListItemIcon>
            <ListItemText>Programming exercise</ListItemText>
          </MenuItem>
        )}
      </Menu>

      {created === "media" && (
        <Suspense>
          <MediaDialog
            courseId={courseId}
            chapterId={chapter.id}
            onClose={close}
          />
        </Suspense>
      )}
      {created === "flashcards" && (
        <AddFlashcardSetModal _chapter={chapter} onClose={close} />
      )}
      {created === "quiz" && (
        <QuizModal
          isOpen
          chapterId={chapter.id}
          _existingQuiz={null}
          onClose={close}
        />
      )}
      {created === "submission" && (
        <SubmissionExerciseModal
          isOpen
          chapterId={chapter.id}
          _existingSubmission={null}
          tasks={[]}
          onClose={close}
        />
      )}
      {created === "assignment" && (
        <CreateAssignmentDialog chapterId={chapter.id} onClose={close} />
      )}
      {created === "uml" && (
        <AddUMLAssignmentModal open chapterId={chapter.id} onClose={close} />
      )}
    </>
  );
}

/** Loads the files of the user, which only this dialog needs. */
function MediaDialog({
  courseId,
  chapterId,
  onClose,
}: {
  courseId: string;
  chapterId: string;
  onClose: () => void;
}) {
  const records = useLazyLoadQuery<CreateContentButtonMediaQuery>(
    graphql`
      query CreateContentButtonMediaQuery($courseId: UUID!) {
        ...MediaRecordSelector
      }
    `,
    { courseId },
    { fetchPolicy: "store-and-network" },
  );
  return (
    <MediaContentModal
      isOpen
      chapterId={chapterId}
      onClose={onClose}
      _mediaRecords={records}
    />
  );
}
