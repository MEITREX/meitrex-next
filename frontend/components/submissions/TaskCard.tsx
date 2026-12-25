import type { LecturerSubmissionPageQuery$data } from "@/__generated__/LecturerSubmissionPageQuery.graphql";
import { plural } from "@/components/assignment/shared/format";
import { Card } from "@/components/ui/Card";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { Chip, IconButton } from "@mui/material";

export type Task =
  LecturerSubmissionPageQuery$data["submissionExerciseForLecturer"]["tasks"][number];

type SkillLevels = Task["item"]["associatedSkills"][number]["skillLevels"];

const LEVELS = [
  ["remember", "Remember"],
  ["understand", "Understand"],
  ["apply", "Apply"],
  ["analyze", "Analyze"],
  ["evaluate", "Evaluate"],
  ["create", "Create"],
] as const;

const capitalised = (word: string) =>
  word.charAt(0).toUpperCase() + word.slice(1).toLowerCase();

/** One task of an exercise with its points and skills. */
export function TaskCard({
  task: { name, number, maxScore, item },
  onEdit,
  onDelete,
}: {
  task: Task;
  /** Both are left out for those who may only look. */
  onEdit?: () => void;
  onDelete?: () => void;
}) {
  const { associatedBloomLevels, associatedSkills } = item;
  return (
    <Card as="li">
      <div className="flex items-start gap-1">
        <div className="min-w-0 grow pt-1">
          <h3 className="text-base font-medium wrap-anywhere">
            {number}. {name}
          </h3>
          <p className="text-sm text-fg-muted">{plural(maxScore, "point")}</p>
        </div>
        {onEdit && (
          <IconButton aria-label={`Edit task ${number}`} onClick={onEdit}>
            <EditOutlined />
          </IconButton>
        )}
        {onDelete && (
          <IconButton aria-label={`Delete task ${number}`} onClick={onDelete}>
            <DeleteOutlined />
          </IconButton>
        )}
      </div>

      {associatedBloomLevels.length > 0 && (
        <div className="mt-2 flex flex-wrap gap-1">
          {associatedBloomLevels.map((level) => (
            <Chip
              key={level}
              label={capitalised(level)}
              size="small"
              variant="outlined"
            />
          ))}
        </div>
      )}
      {associatedSkills.length > 0 ? (
        <ul className="mt-3 flex flex-col gap-2 border-t border-line pt-3">
          {associatedSkills.map((skill) => (
            <li key={skill.id}>
              <span className="wrap-anywhere">{skill.skillName}</span>{" "}
              <span className="text-sm text-fg-muted">
                {skill.skillCategory}
                {skill.isCustomSkill && ", own skill"}
              </span>
              <SkillLevelLine levels={skill.skillLevels} />
            </li>
          ))}
        </ul>
      ) : (
        <p className="mt-2 text-sm text-fg-muted">No skills selected</p>
      )}
    </Card>
  );
}

function SkillLevelLine({ levels }: { levels: SkillLevels }) {
  if (!levels) return null;
  return (
    <p className="text-[13px] text-fg-muted">
      {LEVELS.map(([key, label]) => `${label} ${levels[key]?.value ?? 0}`).join(
        " · ",
      )}
    </p>
  );
}
