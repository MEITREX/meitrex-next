import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { FormControlLabel, Switch } from "@mui/material";
import { useUserSettings } from "./useUserSettings";

export function NotificationSettings() {
  const { settings, save, isSaving } = useUserSettings();
  const { lecture, grade, reply, mention, gamification } =
    settings.notification ?? {};

  return (
    <div className="max-w-2xl">
      <p className="mb-3 text-fg-muted">
        Which notifications do you want to receive?
      </p>
      <Option
        label="Courses"
        description="New contents, chapters that open or close, and uploads that were rejected."
        checked={lecture ?? false}
        disabled={isSaving}
        onChange={(checked) => save({ notification: { lecture: checked } })}
      />
      <Option
        label="Grades"
        description="Your work was graded, or your points have changed."
        checked={grade ?? false}
        disabled={isSaving}
        onChange={(checked) => save({ notification: { grade: checked } })}
      />
      <Option
        label="Answers"
        description="Somebody has answered you in the forum, or accepted your answer."
        checked={reply ?? false}
        disabled={isSaving}
        onChange={(checked) => save({ notification: { reply: checked } })}
      />
      <Option
        label="Mentions"
        description="Somebody has mentioned you in the forum."
        checked={mention ?? false}
        disabled={isSaving}
        onChange={(checked) => save({ notification: { mention: checked } })}
      />
      <GamificationGuard>
        <Option
          label="Gamification"
          description="A reminder of the player type survey, if you have skipped it."
          checked={gamification ?? false}
          disabled={isSaving}
          onChange={(checked) =>
            save({ notification: { gamification: checked } })
          }
        />
      </GamificationGuard>
    </div>
  );
}

function Option({
  label,
  description,
  checked,
  disabled,
  onChange,
}: {
  label: string;
  description: string;
  checked: boolean;
  disabled: boolean;
  onChange: (checked: boolean) => void;
}) {
  return (
    <FormControlLabel
      labelPlacement="start"
      disabled={disabled}
      control={
        <Switch
          checked={checked}
          onChange={(event) => onChange(event.target.checked)}
        />
      }
      label={
        <span className="block">
          <span className="block font-medium">{label}</span>
          <span className="block text-sm text-fg-muted">{description}</span>
        </span>
      }
      sx={{
        width: "100%",
        justifyContent: "space-between",
        gap: 2,
        mx: 0,
        py: 1.5,
        borderBottom: "1px solid var(--mx-line)",
      }}
    />
  );
}
