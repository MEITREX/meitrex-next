import type { BuildNetwork } from "@/__generated__/useSaveExerciseMutation.graphql";
import { FormSection } from "@/components/Form";
import {
  Add,
  ArrowDownward,
  ArrowUpward,
  DeleteOutlined,
} from "@mui/icons-material";
import {
  Button,
  FormControlLabel,
  IconButton,
  MenuItem,
  Switch,
  TextField,
} from "@mui/material";
import { FIELD } from "./RulesSections";
import { type BuildSettings, type Phase, usesStudentMessage } from "./settings";

// Not for the whole field, because its label must keep its font.
const monospace = {
  "& .MuiInputBase-input": { fontFamily: "var(--mx-font-mono)" },
};

/** Image, limits and phases of the build. */
export function BuildSections({
  build,
  showsIde,
  onChange,
}: {
  build: BuildSettings;
  showsIde: boolean;
  onChange: (build: BuildSettings) => void;
}) {
  const set = (change: Partial<BuildSettings>) =>
    onChange({ ...build, ...change });

  return (
    <>
      <FormSection
        title="Build"
        subtitle="A change builds template and solution again. Hand-ins of students stay as they are until you build them again."
      >
        <TextField
          className={FIELD}
          required
          label="Image"
          value={build.buildImage}
          helperText="Has to contain all libraries, because builds normally have no internet access"
          onChange={(event) => set({ buildImage: event.target.value })}
          sx={monospace}
        />
        <TextField
          className={FIELD}
          required
          multiline
          minRows={2}
          label="Paths taken from the student"
          value={build.assignmentPaths}
          helperText="One per line, for example src. Everything else in the student's repository is ignored."
          onChange={(event) => set({ assignmentPaths: event.target.value })}
          sx={monospace}
        />
        <TextField
          className={FIELD}
          label="Directory with hidden tests"
          value={build.hiddenTests}
          placeholder="tests/hidden"
          helperText="Builds of students get this directory of the tests repository only after the due date, so their code can't read it before"
          onChange={(event) => set({ hiddenTests: event.target.value })}
          sx={monospace}
        />
        <TextField
          select
          className={FIELD}
          label="Internet access of builds"
          value={build.network}
          helperText="Works only if the administrators of MEITREX allow it"
          onChange={(event) =>
            set({ network: event.target.value as BuildNetwork })
          }
        >
          <MenuItem value="NONE">No access</MenuItem>
          <MenuItem value="EGRESS">Allowed</MenuItem>
        </TextField>
        {showsIde && (
          <TextField
            className={FIELD}
            label="EduIDE template"
            value={build.eduideTemplate}
            helperText="Leave empty for the usual one of the language"
            onChange={(event) => set({ eduideTemplate: event.target.value })}
          />
        )}
      </FormSection>

      <FormSection
        title="Limits"
        subtitle="For each build, all phases together."
      >
        <TextField
          className={FIELD}
          required
          label="Time in seconds"
          value={build.timeoutSeconds}
          onChange={(event) => set({ timeoutSeconds: event.target.value })}
          slotProps={{ htmlInput: { inputMode: "numeric" } }}
        />
        <TextField
          className={FIELD}
          required
          label="CPU cores"
          value={build.cpuCores}
          onChange={(event) => set({ cpuCores: event.target.value })}
          slotProps={{ htmlInput: { inputMode: "decimal" } }}
        />
        <TextField
          className={FIELD}
          required
          label="Memory in MiB"
          value={build.memoryMb}
          onChange={(event) => set({ memoryMb: event.target.value })}
          slotProps={{ htmlInput: { inputMode: "numeric" } }}
        />
      </FormSection>
    </>
  );
}

/** The scripts of a build, one after the other. */
export function PhaseEditor({
  phases,
  onChange,
}: {
  phases: Phase[];
  onChange: (phases: Phase[]) => void;
}) {
  const update = (index: number, change: Partial<Phase>) =>
    onChange(
      phases.map((phase, i) => (i === index ? { ...phase, ...change } : phase)),
    );

  function move(index: number, by: number) {
    const moved = [...phases];
    [moved[index], moved[index + by]] = [moved[index + by], moved[index]];
    onChange(moved);
  }

  return (
    <section
      aria-labelledby="phases-title"
      className="flex flex-col items-start gap-3 border-t border-line pt-4"
    >
      <div className="sm:pl-4">
        <h2 id="phases-title" className="font-medium">
          Build phases
        </h2>
        <p className="max-w-prose text-sm text-fg-muted">
          Scripts that run one after the other in the tests repository. The code
          of the student is in the directory “assignment”. If a phase before the
          tests fails, the build ends there.
        </p>
      </div>
      <ol className="flex w-full flex-col gap-3">
        {phases.map((phase, index) => (
          <li
            key={phase.key}
            className="flex flex-col gap-3 rounded-card border border-line-strong p-4"
          >
            <div className="flex flex-wrap items-center justify-between gap-2">
              <TextField
                size="small"
                required
                label="Name"
                value={phase.name}
                onChange={(event) =>
                  update(index, { name: event.target.value })
                }
                className="min-w-0 grow basis-40 sm:max-w-80"
              />
              <div className="flex">
                <IconButton
                  aria-label={`Move phase ${phase.name} up`}
                  disabled={index === 0}
                  onClick={() => move(index, -1)}
                >
                  <ArrowUpward />
                </IconButton>
                <IconButton
                  aria-label={`Move phase ${phase.name} down`}
                  disabled={index === phases.length - 1}
                  onClick={() => move(index, 1)}
                >
                  <ArrowDownward />
                </IconButton>
                <IconButton
                  aria-label={`Remove phase ${phase.name}`}
                  onClick={() => onChange(phases.filter((_, i) => i !== index))}
                >
                  <DeleteOutlined />
                </IconButton>
              </div>
            </div>
            <TextField
              required
              multiline
              fullWidth
              minRows={2}
              label="Script"
              value={phase.script}
              onChange={(event) =>
                update(index, { script: event.target.value })
              }
              sx={monospace}
            />
            <TextField
              multiline
              fullWidth
              label="Files with test results"
              value={phase.resultPaths}
              placeholder="build/test-results/test/*.xml"
              helperText="JUnit XML, one path per line. Empty if this phase runs no tests."
              onChange={(event) =>
                update(index, { resultPaths: event.target.value })
              }
              sx={monospace}
            />
            <FormControlLabel
              label="Students can read the log of this phase"
              control={
                <Switch
                  checked={phase.studentLog}
                  onChange={(_, studentLog) => update(index, { studentLog })}
                />
              }
            />
            {usesStudentMessage(phase) && (
              <TextField
                multiline
                fullWidth
                label="Hint for students if this phase fails"
                value={phase.studentMessage}
                placeholder="Your code does not compile. Try it on your computer first."
                helperText="They read this instead of the log. If it is empty, they only learn which phase failed."
                onChange={(event) =>
                  update(index, { studentMessage: event.target.value })
                }
              />
            )}
          </li>
        ))}
      </ol>
      <Button
        variant="outlined"
        color="inherit"
        startIcon={<Add />}
        onClick={() =>
          onChange([
            ...phases,
            {
              key: Math.max(-1, ...phases.map(({ key }) => key)) + 1,
              name: "",
              script: "",
              resultPaths: "",
              studentLog: false,
              studentMessage: "",
            },
          ])
        }
      >
        Add phase
      </Button>
    </section>
  );
}
