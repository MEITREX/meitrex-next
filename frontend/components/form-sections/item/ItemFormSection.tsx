import type { BloomLevel } from "@/src/bloomLevel";
import type { EditFlashcardFragment$data } from "@/__generated__/EditFlashcardFragment.graphql";
import type { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import { once } from "lodash-es";
import type { Dispatch, SetStateAction } from "react";
import { graphql, type PreloadedQuery } from "react-relay";
import { FormSection } from "../../Form";
import { BloomLevelSelect } from "../BloomLevelSelect";
import standardizedCompetencies from "../data/standardized-competency-catalog.json";
import ItemFormSectionAutocompletes from "./ItemFormSectionAutocompletes";
import { SkillChip } from "./ItemFormSectionPreview";
import { processStandardizedCompetencies } from "./standardizedCompentencies";

export const getStandardizedCompetencies = once(() =>
  processStandardizedCompetencies(standardizedCompetencies),
);

export type CreateItem = {
  associatedBloomLevels: BloomLevel[];
  associatedSkills: CreateItemSkill[];
};
export type CreateItemSkill = {
  skillName: string;
  skillCategory: string;
  isCustomSkill: boolean;
};

export type Item = {
  id: string;
  associatedBloomLevels: BloomLevel[];
  associatedSkills: ItemSkill[];
};
export type ItemSkill = {
  id: string;
  skillName: string;
  skillCategory: string;
  isCustomSkill: boolean;
};

/** Turns the read-only item of Relay into one that a form can change. */
export const mapRelayItemToItem = (
  relayItem: Readonly<Pick<EditFlashcardFragment$data, "item" | "itemId">>,
): Item => ({
  id: relayItem.itemId,
  associatedSkills: relayItem.item.associatedSkills.map((skill) => ({
    ...skill,
  })),
  associatedBloomLevels: relayItem.item.associatedBloomLevels as BloomLevel[],
});

export const itemFormSectionFragment = graphql`
  fragment ItemFormSectionNewAllSkillsFragment on Course {
    id
    skills {
      id
      skillName
      skillCategory
      isCustomSkill
    }
  }
`;

export type ItemFormSectionProps =
  | {
      operation: "create";
      item: CreateItem;
      setItem: Dispatch<SetStateAction<CreateItem>>;

      allSkillsQueryRef: PreloadedQuery<allSkillsQuery> | undefined | null;
      required?: boolean;
    }
  | {
      operation: "edit";
      item: CreateItem | Item;
      setItem: Dispatch<SetStateAction<CreateItem | Item>>;

      allSkillsQueryRef: PreloadedQuery<allSkillsQuery> | undefined | null;
      required?: boolean;
    };

/** Which skills a question or flashcard trains, and on which level. */
export default function ItemFormSection({
  item,
  allSkillsQueryRef,
  required = false,
  ...props
}: ItemFormSectionProps) {
  const { associatedBloomLevels, associatedSkills } = item;
  // Both kinds of forms accept an item without ids for its skills.
  const setItem = props.setItem as Dispatch<SetStateAction<CreateItem>>;

  return (
    <FormSection title={`Skills${required ? " *" : ""}`}>
      <BloomLevelSelect
        label="Levels of Bloom's taxonomy"
        value={associatedBloomLevels}
        onChange={(levels) =>
          setItem((item) => ({ ...item, associatedBloomLevels: levels }))
        }
        required={required}
      />
      {associatedSkills.length > 0 && (
        <div
          role="group"
          aria-label="Chosen skills"
          className="flex max-w-full flex-wrap gap-2 sm:max-w-lg"
        >
          {associatedSkills.map((skill, index) => (
            <SkillChip
              key={`${skill.skillCategory}-${skill.skillName}`}
              skill={skill}
              onDelete={() =>
                setItem((item) => ({
                  ...item,
                  associatedSkills: item.associatedSkills.filter(
                    (_, i) => i !== index,
                  ),
                }))
              }
            />
          ))}
        </div>
      )}
      {allSkillsQueryRef && (
        <ItemFormSectionAutocompletes
          selected={associatedSkills}
          onAdd={(skill) =>
            setItem((item) => ({
              ...item,
              associatedSkills: [...item.associatedSkills, skill],
            }))
          }
          allSkillsQueryRef={allSkillsQueryRef}
          required={required}
        />
      )}
      {required && (
        <div className="text-[13px]/[18px] text-error">
          {associatedBloomLevels.length === 0 && (
            <p>Choose at least one level.</p>
          )}
          {associatedSkills.length === 0 && <p>Choose at least one skill.</p>}
        </div>
      )}
    </FormSection>
  );
}
