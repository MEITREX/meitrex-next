import type { CreateItem } from "@/components/form-sections/item/ItemFormSection";

export const NO_SKILLS: CreateItem = {
  associatedBloomLevels: [],
  associatedSkills: [],
};

/** The skills as the shared form fields want them. */
export const toItem = (item: {
  readonly associatedBloomLevels: readonly CreateItem["associatedBloomLevels"][number][];
  readonly associatedSkills: readonly CreateItem["associatedSkills"][number][];
}): CreateItem => ({
  associatedBloomLevels: [...item.associatedBloomLevels],
  associatedSkills: [...item.associatedSkills],
});

/** Skills that exist already keep their id. */
export const toSkillInputs = (item: CreateItem) =>
  item.associatedSkills.map((skill) => ({
    id: "id" in skill ? (skill.id as string) : undefined,
    skillName: skill.skillName,
    skillCategory: skill.skillCategory,
    isCustomSkill: skill.isCustomSkill,
  }));
