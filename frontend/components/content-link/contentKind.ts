import type { MediaType } from "@/__generated__/ContentLinkFragment.graphql";
import {
  AccountTreeOutlined,
  AssignmentOutlined,
  DescriptionOutlined,
  HeadphonesOutlined,
  ImageOutlined,
  LanguageOutlined,
  PermMediaOutlined,
  PlayArrowRounded,
  QuizOutlined,
  SlideshowOutlined,
  type SvgIconComponent,
  StyleOutlined,
  Terminal,
  UploadFileOutlined,
} from "@mui/icons-material";

export type ContentKind = {
  /** Decides the colour, see TypeChip. */
  type: "media" | "quiz" | "assignment" | "flashcards";
  label: string;
  icon: SvgIconComponent;
  /** What a button that opens the content says. */
  action: string;
  /** Part of the address behind the course. */
  path: string;
};

const mediaKinds: Record<string, [string, SvgIconComponent, string]> = {
  AUDIO: ["Audio", HeadphonesOutlined, "Listen"],
  DOCUMENT: ["Document", DescriptionOutlined, "Read document"],
  IMAGE: ["Image", ImageOutlined, "View image"],
  PRESENTATION: ["Slides", SlideshowOutlined, "Open slides"],
  URL: ["Link", LanguageOutlined, "Open link"],
  VIDEO: ["Video", PlayArrowRounded, "Watch video"],
};

/** Name, icon and address of a content by its GraphQL type. */
export function contentKind(
  typename: string,
  details: {
    mediaTypes?: readonly MediaType[];
    assignmentType?: string;
  } = {},
): ContentKind {
  switch (typename) {
    case "QuizAssessment":
      return {
        type: "quiz",
        label: "Quiz",
        icon: QuizOutlined,
        action: "Start quiz",
        path: "quiz",
      };
    case "FlashcardSetAssessment":
      return {
        type: "flashcards",
        label: "Flashcards",
        icon: StyleOutlined,
        action: "Learn flashcards",
        path: "flashcards",
      };
    case "SubmissionAssessment":
      return {
        type: "assignment",
        label: "Submission",
        icon: UploadFileOutlined,
        action: "Open submission",
        path: "submissions",
      };
    case "UmlAssessment":
      return {
        type: "assignment",
        label: "UML exercise",
        icon: AccountTreeOutlined,
        action: "Open exercise",
        path: "uml",
      };
    case "AssignmentAssessment": {
      const isCode = details.assignmentType === "CODE_ASSIGNMENT";
      return {
        type: "assignment",
        label: isCode
          ? "Programming exercise"
          : details.assignmentType === "PHYSICAL_TEST"
            ? "Test"
            : "Exercise sheet",
        icon: isCode ? Terminal : AssignmentOutlined,
        action: isCode ? "Open exercise" : "Open results",
        path: "assignment",
      };
    }
    default: {
      const types = new Set(details.mediaTypes);
      const [label, icon, action] = (types.size === 1 &&
        mediaKinds[[...types][0]]) || ["Media", PermMediaOutlined, "Open"];
      return { type: "media", label, icon, action, path: "media" };
    }
  }
}
