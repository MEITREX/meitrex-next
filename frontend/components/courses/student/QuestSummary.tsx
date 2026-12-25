import QuestList from "@/app/courses/[courseId]/quests/QuestItem";
import { Card } from "@/components/ui/Card";
import { ExpandMore, TaskAltRounded, TrackChanges } from "@mui/icons-material";
import { type ReactNode, useId, useState } from "react";
import type { StudentChapters } from "./useStudentChapters";

/**
 * Today's quests in one line beside the next content, so that they don't push
 * the chapters down. Unfolds to the whole list.
 */
export function QuestSummary({
  dailyQuests: { quests, rewardMultiplier },
  children,
}: {
  dailyQuests: StudentChapters["dailyQuests"];
  /** What the student should do next. */
  children: ReactNode;
}) {
  const listId = useId();
  const [isOpen, setIsOpen] = useState(false);
  const open = quests.filter(({ completed }) => !completed);
  const Icon = open.length === 0 ? TaskAltRounded : TrackChanges;

  return (
    <>
      <div className="grid gap-3 xl:grid-cols-[2fr_1fr] xl:gap-4">
        {children}
        <Card
          as="button"
          type="button"
          aria-expanded={isOpen}
          aria-controls={isOpen ? listId : undefined}
          onClick={() => setIsOpen(!isOpen)}
          className="flex! w-full cursor-pointer items-center gap-3.5"
        >
          <Icon
            className={`flex-none ${open.length === 0 ? "text-success" : "text-primary"}`}
          />
          <span className="flex min-w-0 grow flex-col gap-0.5">
            <span className="text-[13px]/[18px] text-fg-muted">
              Daily quests, {quests.length - open.length} of {quests.length}{" "}
              done
            </span>
            <span className="font-medium wrap-anywhere">
              {open[0]?.name ?? "All done for today"}
            </span>
          </span>
          <ExpandMore
            className={`flex-none text-fg-muted transition-transform ${isOpen ? "rotate-180" : ""}`}
          />
        </Card>
      </div>
      {isOpen && (
        <div id={listId}>
          <QuestList questsProp={quests} streak={rewardMultiplier} />
        </div>
      )}
    </>
  );
}
