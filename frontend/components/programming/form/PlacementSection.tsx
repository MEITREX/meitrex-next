import type {
  PlacementSectionFragment$data,
  PlacementSectionFragment$key,
} from "@/__generated__/PlacementSectionFragment.graphql";
import { FormSection } from "@/components/Form";
import { MenuItem, TextField } from "@mui/material";
import { graphql, useFragment } from "react-relay";
import { FIELD } from "./RulesSections";

/** Where the exercise appears. Without a stage it is only in the chapter. */
export type Placement = {
  chapterId: string;
  stageId: string;
  isRequired: boolean;
};

const chaptersFragment = graphql`
  fragment PlacementSectionFragment on Course {
    chapters {
      elements {
        id
        title
        number
        sections {
          id
          name
          stages {
            id
            position
            requiredContents {
              id
            }
            optionalContents {
              id
            }
          }
        }
      }
    }
  }
`;

type Chapter = PlacementSectionFragment$data["chapters"]["elements"][number];

export function useChapters(_course: PlacementSectionFragment$key) {
  const { chapters } = useFragment(chaptersFragment, _course);
  return chapters.elements.toSorted((a, b) => a.number - b.number);
}

/** The stages of a chapter with a name that tells them apart. */
export function stagesOf(chapter: Chapter | undefined) {
  return (chapter?.sections ?? []).flatMap((section) =>
    section.stages
      .toSorted((a, b) => a.position - b.position)
      .map((stage, index) => ({
        ...stage,
        sectionId: section.id,
        label: `${section.name}, stage ${index + 1}`,
      })),
  );
}

export function PlacementSection({
  chapters,
  placement,
  disabled,
  onChange,
}: {
  chapters: Chapter[];
  placement: Placement;
  disabled: boolean;
  onChange: (placement: Placement) => void;
}) {
  const stages = stagesOf(
    chapters.find((chapter) => chapter.id === placement.chapterId),
  );
  return (
    <FormSection title="Place in the course">
      <TextField
        select
        required
        className={FIELD}
        label="Chapter"
        value={placement.chapterId}
        disabled={disabled}
        onChange={(event) =>
          onChange({ ...placement, chapterId: event.target.value, stageId: "" })
        }
      >
        {chapters.map((chapter) => (
          <MenuItem
            key={chapter.id}
            value={chapter.id}
            sx={{ whiteSpace: "normal" }}
          >
            {chapter.number}. {chapter.title}
          </MenuItem>
        ))}
      </TextField>
      <TextField
        select
        className={FIELD}
        label="Section and stage"
        value={placement.stageId}
        disabled={disabled}
        onChange={(event) =>
          onChange({ ...placement, stageId: event.target.value })
        }
        slotProps={{
          select: { displayEmpty: true },
          inputLabel: { shrink: true },
        }}
      >
        <MenuItem value="">None yet</MenuItem>
        {stages.map((stage) => (
          <MenuItem
            key={stage.id}
            value={stage.id}
            sx={{ whiteSpace: "normal" }}
          >
            {stage.label}
          </MenuItem>
        ))}
      </TextField>
      {placement.stageId && (
        <TextField
          select
          className={FIELD}
          label="In this stage it is"
          value={placement.isRequired ? "required" : "optional"}
          disabled={disabled}
          onChange={(event) =>
            onChange({
              ...placement,
              isRequired: event.target.value === "required",
            })
          }
        >
          <MenuItem value="required">Required for the next stage</MenuItem>
          <MenuItem value="optional">Optional</MenuItem>
        </TextField>
      )}
    </FormSection>
  );
}
