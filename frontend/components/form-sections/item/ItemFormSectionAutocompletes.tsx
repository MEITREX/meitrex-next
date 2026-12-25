import type { ItemFormSectionNewAllSkillsFragment$key } from "@/__generated__/ItemFormSectionNewAllSkillsFragment.graphql";
import type { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import {
  Autocomplete,
  Chip,
  createFilterOptions,
  TextField,
} from "@mui/material";
import { useMemo, useState } from "react";
import {
  type PreloadedQuery,
  useFragment,
  usePreloadedQuery,
} from "react-relay";
import { AllSkillQuery } from "./allSkillsQuery";
import InfoPopover from "./InfoPopover";
import {
  type CreateItemSkill,
  getStandardizedCompetencies,
  itemFormSectionFragment,
} from "./ItemFormSection";
import {
  type AreaOption,
  areaOptions,
  sameSkill,
  type SkillOption,
  skillOptions,
} from "./skillOptions";

const filterAreas = createFilterOptions<AreaOption>({ trim: true });
const filterSkills = createFilterOptions<SkillOption>({
  trim: true,
  limit: 100,
});

/** Area of new skills if the user has not chosen one. */
const CUSTOM_AREA = "Custom";

/** Finds skills, in one knowledge area or in all, or adds new ones. */
export default function ItemFormSectionAutocompletes({
  selected,
  onAdd,
  allSkillsQueryRef,
  required,
}: {
  selected: readonly CreateItemSkill[];
  onAdd: (skill: CreateItemSkill) => void;
  allSkillsQueryRef: PreloadedQuery<allSkillsQuery>;
  required: boolean;
}) {
  const { coursesByIds } = usePreloadedQuery<allSkillsQuery>(
    AllSkillQuery,
    allSkillsQueryRef,
  );
  const course = useFragment<ItemFormSectionNewAllSkillsFragment$key>(
    itemFormSectionFragment,
    coursesByIds[0],
  );
  const {
    staticSkillCategorySkillMap: catalogue,
    staticSkillCategoryTitleShortNameMap: shortNames,
  } = getStandardizedCompetencies();
  const [area, setArea] = useState<AreaOption | null>(null);

  const used = useMemo(
    // Relay may have dropped the skills if the dialog was open for long.
    () => [...selected, ...(course?.skills ?? [])],
    [selected, course],
  );
  const areas = useMemo(() => areaOptions(used, catalogue), [used, catalogue]);
  const skills = useMemo(
    () => skillOptions(used, catalogue, area?.name),
    [used, catalogue, area],
  );

  return (
    <>
      <div className="flex w-full items-center gap-1 sm:w-96">
        <Autocomplete
          fullWidth
          options={areas}
          value={area}
          onChange={(_, area) => setArea(area)}
          getOptionLabel={({ name }) => name}
          getOptionKey={({ name }) => name}
          isOptionEqualToValue={(option, value) => option.name === value.name}
          groupBy={({ isUsed, isNew }) =>
            isNew
              ? "New area"
              : isUsed
                ? "Used in this course"
                : "Standard areas"
          }
          filterOptions={(options, state) => {
            const filtered = filterAreas(options, state);
            const name = state.inputValue.trim();
            return name && filtered.length === 0
              ? [{ name, isCustom: true, isUsed: false, isNew: true }]
              : filtered;
          }}
          renderInput={(params) => (
            <TextField {...params} label="Knowledge area" />
          )}
          renderOption={({ key, ...props }, { name, isCustom, isNew }) => (
            <li key={key} {...props}>
              <span className="wrap-anywhere">
                {isNew && "Add: "}
                {name}
              </span>
              {isCustom && <SmallChip label="Custom" />}
            </li>
          )}
        />
        <InfoPopover label="About knowledge areas">
          Knowledge areas group skills. The standard ones come from the IEEE
          competencies for computer science. If none of them fits, type a name
          to add an area of your own.
        </InfoPopover>
      </div>
      <div className="flex w-full items-center gap-1 sm:w-96">
        <Autocomplete
          fullWidth
          // With "multiple" the field is empty again after each choice.
          multiple
          value={[] as SkillOption[]}
          onChange={(_, [skill]) => {
            if (!skill || selected.some((x) => sameSkill(x, skill))) return;
            const { skillName, skillCategory, isCustomSkill } = skill;
            onAdd({ skillName, skillCategory, isCustomSkill });
          }}
          options={skills}
          getOptionLabel={({ skillName, skillCategory }) =>
            area ? skillName : `${skillName} [${skillCategory}]`
          }
          getOptionKey={(x) => `${x.skillCategory}/${x.skillName}`}
          getOptionDisabled={(option) =>
            selected.some((x) => sameSkill(x, option))
          }
          filterOptions={(options, state) => {
            const filtered = filterSkills(options, state);
            const skillName = state.inputValue.trim();
            const exists = options.some(
              (x) => x.skillName.toLowerCase() === skillName.toLowerCase(),
            );
            return skillName && !exists
              ? [
                  {
                    skillName,
                    skillCategory: area?.name ?? CUSTOM_AREA,
                    isCustomSkill: true,
                    isNew: true,
                  },
                  ...filtered,
                ]
              : filtered;
          }}
          renderInput={(params) => (
            <TextField
              {...params}
              label={`${area ? `Skills in ${area.name}` : "All skills"}${required ? " *" : ""}`}
            />
          )}
          renderOption={({ key, ...props }, skill) => (
            <li key={key} {...props}>
              <span className="wrap-anywhere">
                {skill.isNew && "Add: "}
                {skill.skillName}
              </span>
              {!area ? (
                <SmallChip
                  label={shortNames[skill.skillCategory] || skill.skillCategory}
                  title={skill.skillCategory}
                />
              ) : (
                skill.isCustomSkill && <SmallChip label="Custom" />
              )}
            </li>
          )}
        />
        <InfoPopover label="About skills">
          Search for a skill, or type a new one to add it. New skills go to the
          chosen knowledge area, or to “{CUSTOM_AREA}” if none is chosen.
        </InfoPopover>
      </div>
    </>
  );
}

function SmallChip({ label, title }: { label: string; title?: string }) {
  return (
    <Chip
      label={label}
      title={title}
      variant="outlined"
      size="small"
      sx={{ ml: 1 }}
    />
  );
}
