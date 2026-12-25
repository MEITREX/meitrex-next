import { countBy, orderBy, uniqBy } from "lodash-es";
import type { CreateItemSkill } from "./ItemFormSection";
import type { MappedSkillType } from "./standardizedCompentencies";

export type AreaOption = {
  name: string;
  isCustom: boolean;
  isUsed: boolean;
  /** Typed in by the user and not known yet. */
  isNew?: boolean;
};

export type SkillOption = CreateItemSkill & { isNew?: boolean };

type Catalogue = Record<string, MappedSkillType[]>;

export const sameSkill = (a: CreateItemSkill, b: CreateItemSkill) =>
  a.skillName === b.skillName && a.skillCategory === b.skillCategory;

/** Areas of the course, the most used first, then those of the catalogue. */
export function areaOptions(
  used: readonly CreateItemSkill[],
  catalogue: Catalogue,
): AreaOption[] {
  const uses = countBy(used, ({ skillCategory }) => skillCategory);
  return orderBy(
    [...new Set([...Object.keys(uses), ...Object.keys(catalogue)])].map(
      (name) => ({ name, isCustom: !catalogue[name], isUsed: name in uses }),
    ),
    [({ name }) => uses[name] ?? 0, "name"],
    ["desc", "asc"],
  );
}

/** Skills of the course and the catalogue, in one area or in all. */
export function skillOptions(
  used: readonly CreateItemSkill[],
  catalogue: Catalogue,
  area: string | undefined,
): SkillOption[] {
  const standard = Object.entries(catalogue).flatMap(
    ([skillCategory, skills]) =>
      skills.map(({ skillName }) => ({
        skillName,
        skillCategory,
        isCustomSkill: false,
      })),
  );
  const all = [
    ...used.map(({ skillName, skillCategory, isCustomSkill }) => ({
      skillName,
      skillCategory,
      isCustomSkill,
    })),
    ...standard,
  ].filter(({ skillCategory }) => area === undefined || skillCategory === area);
  return orderBy(
    uniqBy(all, (x) => `${x.skillCategory}/${x.skillName}`),
    ["skillName", "skillCategory"],
  );
}
