import { Chip, type ChipProps } from "@mui/material";
import { capitalize } from "lodash-es";
import {
  type CreateItem,
  getStandardizedCompetencies,
} from "./ItemFormSection";

export type ItemFormSectionPreviewProps = {
  item: CreateItem;
};

/** Shows the Bloom levels and skills of a question or flashcard. */
export default function ItemFormSectionPreview({
  item,
}: ItemFormSectionPreviewProps) {
  return (
    <div className="flex min-w-0 flex-wrap gap-2">
      {item.associatedBloomLevels.map((level) => (
        <Chip
          key={level}
          label={capitalize(level)}
          title="Level of Bloom's taxonomy"
        />
      ))}
      {item.associatedSkills.map((skill) => (
        <SkillChip
          key={`${skill.skillCategory}-${skill.skillName}`}
          skill={skill}
        />
      ))}
    </div>
  );
}

/** Skill with the short name of its knowledge area; long names wrap. */
export function SkillChip({
  skill: { skillCategory, skillName },
  ...props
}: {
  skill: { skillCategory: string; skillName: string };
} & Pick<ChipProps, "onDelete">) {
  const { staticSkillCategoryTitleShortNameMap: shortNames } =
    getStandardizedCompetencies();
  return (
    <Chip
      variant="outlined"
      title={skillCategory}
      label={`${shortNames[skillCategory] || skillCategory}: ${skillName}`}
      sx={{
        height: "auto",
        minHeight: 32,
        maxWidth: "100%",
        "& .MuiChip-label": { whiteSpace: "normal", py: 0.5 },
      }}
      {...props}
    />
  );
}
