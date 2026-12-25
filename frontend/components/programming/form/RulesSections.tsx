import type {
  ProgrammingScoring,
  SubmissionPolicyKind,
} from "@/__generated__/useSaveExerciseMutation.graphql";
import { FormSection } from "@/components/Form";
import { FormControlLabel, MenuItem, Switch, TextField } from "@mui/material";
import { DateTimePicker } from "@mui/x-date-pickers";
import { isPositive, type Rules } from "./settings";

export const FIELD = "w-96 max-w-full";

/** Dates, how submissions count, and how students get to the code. */
export function RulesSections({
  rules,
  ideAvailable,
  onChange,
}: {
  rules: Rules;
  /** EduIDE exists here and is switched on in the course. */
  ideAvailable: boolean;
  onChange: (rules: Rules) => void;
}) {
  const set = (change: Partial<Rules>) => onChange({ ...rules, ...change });

  return (
    <>
      <FormSection
        title="Dates"
        subtitle="Both are optional. Tests can be hidden until the due date if there is one."
      >
        <DateTimePicker
          className={FIELD}
          label="Release date"
          ampm={false}
          value={rules.releaseDate}
          onChange={(releaseDate) => set({ releaseDate })}
          slotProps={{
            field: { clearable: true },
            textField: {
              helperText: "Without one, students can start at once",
            },
          }}
        />
        <DateTimePicker
          className={FIELD}
          label="Due date"
          ampm={false}
          value={rules.dueDate}
          onChange={(dueDate) => set({ dueDate })}
          slotProps={{
            field: { clearable: true },
            textField: { helperText: "Pushes after this moment are refused" },
          }}
        />
      </FormSection>

      <FormSection
        title="Hand-ins"
        subtitle="Every push of a student is a hand-in."
      >
        <TextField
          select
          className={FIELD}
          label="What counts"
          value={rules.scoring}
          onChange={(event) =>
            set({ scoring: event.target.value as ProgrammingScoring })
          }
        >
          <MenuItem value="LATEST">The latest hand-in</MenuItem>
          <MenuItem value="BEST">The best hand-in</MenuItem>
        </TextField>
        <TextField
          select
          className={FIELD}
          label="Number of hand-ins"
          value={rules.policy}
          onChange={(event) =>
            set({ policy: event.target.value as SubmissionPolicyKind })
          }
        >
          <MenuItem value="NONE">Without a limit</MenuItem>
          <MenuItem value="LOCK">Limited, then no more pushes</MenuItem>
          <MenuItem value="PENALTY">
            Unlimited, but further ones cost points
          </MenuItem>
        </TextField>
        {rules.policy !== "NONE" && (
          <TextField
            className={FIELD}
            required
            label={
              rules.policy === "LOCK"
                ? "Allowed hand-ins"
                : "Hand-ins without a deduction"
            }
            value={rules.policyLimit}
            error={!!rules.policyLimit && !isPositive(rules.policyLimit)}
            onChange={(event) => set({ policyLimit: event.target.value })}
            slotProps={{ htmlInput: { inputMode: "numeric" } }}
          />
        )}
        {rules.policy === "PENALTY" && (
          <TextField
            className={FIELD}
            required
            label="Points deducted for each further one"
            value={rules.policyPenalty}
            error={!!rules.policyPenalty && !isPositive(rules.policyPenalty)}
            onChange={(event) => set({ policyPenalty: event.target.value })}
            slotProps={{ htmlInput: { inputMode: "decimal" } }}
          />
        )}
      </FormSection>

      <FormSection title="Ways to work on it">
        {ideAvailable && (
          <FormControlLabel
            label="In the browser with EduIDE"
            control={
              <Switch
                checked={rules.eduide}
                onChange={(_, eduide) => set({ eduide })}
              />
            }
          />
        )}
        <FormControlLabel
          label="On their own computer: students can clone the repository"
          control={
            <Switch
              checked={rules.localClone}
              onChange={(_, localClone) => set({ localClone })}
            />
          }
        />
        {!rules.localClone && (
          <p className="text-sm text-fg-muted">
            Cloning is then not offered. It can&apos;t be prevented completely,
            because EduIDE has access to the repository as well.
          </p>
        )}
      </FormSection>
    </>
  );
}
