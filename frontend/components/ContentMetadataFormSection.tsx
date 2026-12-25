import { Autocomplete, Chip, TextField } from "@mui/material";
import { DatePicker } from "@mui/x-date-pickers";
import dayjs, { Dayjs } from "dayjs";
import { useEffect, useState } from "react";
import { FormSection } from "./Form";
import { PointsSlider } from "./form-sections/PointsSlider";

export type ContentMetadataPayload = {
  name: string;
  suggestedDate: string;
  rewardPoints: number;
  tagNames: readonly string[];
};

export function ContentMetadataFormSection({
  onChange,
  metadata,
  suggestedTags,
  disableName = false,
}: {
  onChange: (side: ContentMetadataPayload | null) => void;
  metadata?: ContentMetadataPayload | null;
  suggestedTags: string[];
  disableName?: boolean;
}) {
  const [name, setName] = useState(metadata?.name ?? "");
  const [suggestedDate, setSuggestedDate] = useState(
    metadata ? dayjs(metadata.suggestedDate) : null,
  );
  const [tags, setTags] = useState<string[]>([...(metadata?.tagNames ?? [])]);

  const [rewardPoints, setRewardPoints] = useState(metadata?.rewardPoints ?? 0);

  const valid =
    name.trim() != "" &&
    suggestedDate != null &&
    suggestedDate.isValid() &&
    rewardPoints >= 0;

  useEffect(() => {
    onChange(
      valid
        ? {
            name,
            suggestedDate: suggestedDate.toISOString(),
            rewardPoints,
            tagNames: tags,
          }
        : null,
    );
  }, [name, suggestedDate, tags, rewardPoints, valid, onChange]);

  const suggestedTagsF = suggestedTags.filter((x) => !tags.includes(x));

  return (
    <FormSection title="Content details">
      <TextField
        className="w-full sm:w-96"
        label="Name"
        variant="outlined"
        value={name}
        error={!!metadata && name.trim() == ""}
        onChange={(e) => setName(e.target.value)}
        required
        disabled={disableName}
      />
      <DatePicker
        label="Suggested date"
        value={suggestedDate}
        onChange={(newValue: Dayjs | null) => setSuggestedDate(newValue)}
        slotProps={{
          textField: {
            className: "w-full sm:w-96",
            required: true,
            helperText: "A suggestion for students, not a due date",
            error:
              (metadata != null && suggestedDate == null) ||
              (suggestedDate != null && !suggestedDate.isValid()),
          },
        }}
      />

      <PointsSlider
        label="Reward points"
        value={rewardPoints}
        onChange={setRewardPoints}
      />

      <Autocomplete
        multiple
        options={[]}
        freeSolo
        value={tags}
        className="w-full sm:w-96"
        onChange={(_, newValue: string[]) => {
          setTags(newValue);
        }}
        renderValue={(value: readonly string[], getItemProps) =>
          value.map((option: string, index: number) => {
            const { key, ...tagProps } = getItemProps({ index });
            return (
              <Chip key={key} variant="outlined" label={option} {...tagProps} />
            );
          })
        }
        renderInput={(params) => <TextField {...params} label="Tags" />}
      />

      {suggestedTagsF.length > 0 && (
        <>
          <div className="-mb-1 text-[13px]/[18px] text-fg-muted">
            Suggested tags
          </div>
          <div className="flex gap-2 flex-wrap">
            {suggestedTagsF.slice(0, 10).map((tag) => (
              <Chip
                key={tag}
                label={tag}
                onClick={() => setTags([...tags, tag])}
              />
            ))}
          </div>
        </>
      )}
    </FormSection>
  );
}
