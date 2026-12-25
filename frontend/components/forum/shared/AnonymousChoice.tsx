import { usePublicSettings } from "@/src/publicSettings";
import { Checkbox, FormControlLabel } from "@mui/material";
import { useForumPlace } from "../useForum";

/** Shown only where the course allows anonymous posts. */
export function AnonymousChoice({
  checked,
  onChange,
}: {
  checked: boolean;
  onChange: (isAnonymous: boolean) => void;
}) {
  const { courseId } = useForumPlace();
  if (!usePublicSettings(courseId).isOn("media.forum.anonymous-posts")) {
    return null;
  }
  return (
    <FormControlLabel
      sx={{ alignItems: "flex-start", mr: 0 }}
      control={
        <Checkbox
          checked={checked}
          onChange={(_, isChecked) => onChange(isChecked)}
        />
      }
      label={
        <span className="block pt-2">
          Post anonymously
          <span className="block text-[13px]/[18px] text-fg-muted">
            Nobody in the course sees your name, and you get no points for it.
          </span>
        </span>
      }
    />
  );
}
