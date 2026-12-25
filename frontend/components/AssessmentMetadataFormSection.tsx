import type { SkillType } from "@/__generated__/AddFlashcardSetModalMutation.graphql";
import { Checkbox, FormControlLabel, TextField } from "@mui/material";
import { useEffect, useState } from "react";
import { FormSection } from "./Form";
import { BloomLevelSelect } from "./form-sections/BloomLevelSelect";
import { PointsSlider } from "./form-sections/PointsSlider";

export type AssessmentMetadataPayload = {
  skillTypes: readonly SkillType[];
  skillPoints: number;
  initialLearningInterval?: number | null;
};

export function AssessmentMetadataFormSection({
  onChange,
  metadata,
  isRepeatable = true,
}: {
  onChange: (side: AssessmentMetadataPayload | null) => void;
  metadata?: AssessmentMetadataPayload | null;
  isRepeatable?: boolean;
}) {
  const [isRepeated, setIsRepeated] = useState(
    metadata?.initialLearningInterval != null,
  );
  const [interval, setInterval] = useState(
    metadata?.initialLearningInterval ?? null,
  );
  const [skillTypes, setSkillTypes] = useState<readonly SkillType[]>(
    metadata?.skillTypes ?? [],
  );
  const [skillPoints, setSkillPoints] = useState(
    Number(metadata?.skillPoints) || 50,
  );
  const valid =
    skillTypes.length > 0 &&
    (!isRepeated || (interval !== null && interval > 0));

  useEffect(() => {
    onChange(
      valid
        ? {
            skillTypes,
            skillPoints,
            initialLearningInterval: isRepeated ? interval : undefined,
          }
        : null,
    );
  }, [skillTypes, skillPoints, isRepeated, valid, interval, onChange]);

  return (
    <FormSection title="Assessment details">
      <BloomLevelSelect
        label="Skill type"
        value={skillTypes}
        onChange={setSkillTypes}
        required
      />
      <PointsSlider
        label="Skill points"
        value={skillPoints}
        onChange={setSkillPoints}
      />
      {isRepeatable && (
        <FormControlLabel
          control={
            <Checkbox
              checked={isRepeated}
              onChange={(_, checked) => setIsRepeated(checked)}
            />
          }
          label="Students should repeat this content"
        />
      )}
      {isRepeated && (
        <TextField
          className="w-full sm:w-96"
          type="number"
          label="Interval in days"
          value={interval ?? ""}
          error={interval !== null && interval <= 0}
          helperText={
            interval !== null && interval <= 0
              ? "Please enter a positive value"
              : undefined
          }
          onChange={({ target: { value } }) =>
            setInterval(value === "" ? null : parseInt(value))
          }
          slotProps={{ htmlInput: { min: 1 } }}
          required
        />
      )}
    </FormSection>
  );
}
