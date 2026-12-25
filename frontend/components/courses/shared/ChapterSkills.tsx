import { Button } from "@mui/material";
import { orderBy, uniqBy } from "lodash-es";
import { useState } from "react";
import { SkillBadge } from "./SkillBadge";

type Skill = {
  readonly id: string;
  readonly skillName: string;
  readonly skillCategory: string;
  readonly skillValue?: { readonly skillValue: number };
};

const FEW = 6;

/** The skills a chapter trains, with the student's progress if it is known. */
export function ChapterSkills({
  skills,
}: {
  skills: readonly (Skill | null | undefined)[];
}) {
  const [showsAll, setShowsAll] = useState(false);
  const unique = orderBy(
    uniqBy(
      skills.filter((skill) => skill != null),
      ({ skillCategory, skillName }) => `${skillCategory}/${skillName}`,
    ),
    ["skillCategory", "skillName"],
  );
  if (unique.length === 0) return null;
  const visible = showsAll ? unique : unique.slice(0, FEW);

  return (
    <div className="flex flex-col gap-3">
      <h4 className="text-base font-medium">Skills in this chapter</h4>
      <ul className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,240px),1fr))] gap-x-4 gap-y-3">
        {visible.map(({ id, skillName, skillCategory, skillValue }) => (
          <li key={id} className="flex min-w-0 items-center gap-3">
            {skillValue && <SkillBadge value={skillValue.skillValue * 100} />}
            <span className="flex min-w-0 flex-col">
              <span className="leading-[1.35] wrap-anywhere">{skillName}</span>
              <span className="text-[13px]/[18px] text-fg-muted wrap-anywhere">
                {skillCategory}
              </span>
            </span>
          </li>
        ))}
      </ul>
      {unique.length > FEW && (
        <Button
          onClick={() => setShowsAll(!showsAll)}
          sx={{ alignSelf: "flex-start" }}
        >
          {showsAll ? "Show fewer" : `Show all ${unique.length} skills`}
        </Button>
      )}
    </div>
  );
}
