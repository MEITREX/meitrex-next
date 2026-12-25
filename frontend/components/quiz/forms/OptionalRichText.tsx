import { MediaRecordSelector$key } from "@/__generated__/MediaRecordSelector.graphql";
import { RichTextEditor } from "@/components/RichTextEditor";
import { Add } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useState } from "react";

/** An editor that stays out of the way until it is needed. */
export function OptionalRichText({
  label,
  value,
  onChange,
  mediaRecords,
}: {
  label: string;
  value: string | null;
  onChange: (value: string) => void;
  mediaRecords: MediaRecordSelector$key;
}) {
  const [isOpen, setOpen] = useState(value !== null);
  const [isAdded, setAdded] = useState(false);

  if (!isOpen) {
    return (
      <Button
        startIcon={<Add />}
        onClick={() => {
          setOpen(true);
          setAdded(true);
        }}
      >
        Add {label.toLowerCase()}
      </Button>
    );
  }
  return (
    <RichTextEditor
      _allRecords={mediaRecords}
      label={label}
      initialValue={value ?? ""}
      onChange={onChange}
      autoFocus={isAdded}
    />
  );
}
