import { Suggestion } from "@/components/Suggestion";
import { ExpandMore } from "@mui/icons-material";
import { Collapse } from "@mui/material";
import { partition } from "lodash-es";
import { useId, useState } from "react";
import type { Area, Task } from "./knowledgeAreas";
import { ProgressLine } from "./ProgressLine";
import type { PreviousProgress } from "./usePreviousProgress";

/** A knowledge area that unfolds to its skills and the tasks for them. */
export function KnowledgeArea({
  courseId,
  area,
  previous,
  showsAverage,
  isOpen,
  onToggle,
}: {
  courseId: string;
  area: Area;
  previous: PreviousProgress;
  showsAverage: boolean;
  isOpen: boolean;
  onToggle: () => void;
}) {
  const panelId = useId();
  const [selectedKey, setSelectedKey] = useState<string | null>(null);
  const selected = area.skills.find(({ key }) => key === selectedKey);
  const [urgent, others] = partition(
    (selected ?? area).tasks,
    ({ isUrgent }) => isUrgent,
  );

  return (
    <section className="rounded-card border border-line-strong">
      <h3>
        <button
          type="button"
          aria-expanded={isOpen}
          aria-controls={isOpen ? panelId : undefined}
          onClick={onToggle}
          className="flex w-full cursor-pointer items-center gap-3 rounded-card px-3 py-3.5 text-left hover:bg-surface-hover sm:px-5"
        >
          <ExpandMore
            className={`flex-none text-fg-muted transition-transform ${isOpen ? "rotate-180" : ""}`}
          />
          <ProgressLine
            isLarge
            progress={area}
            previousValue={previous.get(area.key)}
            showsAverage={showsAverage}
          />
        </button>
      </h3>
      <Collapse in={isOpen} mountOnEnter unmountOnExit>
        <div
          id={panelId}
          className="grid gap-6 px-3 pt-2 pb-5 sm:px-5 wide:grid-cols-2"
        >
          <div className="min-w-0">
            <h4 className="font-medium">Skills</h4>
            <p className="mb-2 text-sm/5 text-fg-muted">
              Choose a skill to see only its tasks.
            </p>
            <ul className="flex flex-col gap-2">
              {area.skills.map((skill) => {
                const isSelected = skill === selected;
                return (
                  <li key={skill.key}>
                    <button
                      type="button"
                      aria-pressed={isSelected}
                      onClick={() =>
                        setSelectedKey(isSelected ? null : skill.key)
                      }
                      className={`flex w-full cursor-pointer rounded-box px-3 py-2.5 text-left ${
                        isSelected
                          ? "border-2 border-primary"
                          : "border border-line-strong hover:bg-surface-hover"
                      }`}
                    >
                      <ProgressLine
                        progress={skill}
                        previousValue={previous.get(skill.key)}
                        showsAverage={showsAverage}
                      />
                    </button>
                  </li>
                );
              })}
            </ul>
          </div>
          <div className="flex min-w-0 flex-col gap-4" aria-live="polite">
            <h4 className="font-medium wrap-anywhere">
              {selected ? `Tasks for ${selected.name}` : "Recommended tasks"}
            </h4>
            {urgent.length + others.length === 0 && (
              <p className="text-fg-muted">
                There is nothing to do here right now.
              </p>
            )}
            <Tasks
              title="Planned for earlier"
              courseId={courseId}
              tasks={urgent}
            />
            <Tasks
              title={urgent.length > 0 ? "Other tasks" : undefined}
              courseId={courseId}
              tasks={others}
            />
          </div>
        </div>
      </Collapse>
    </section>
  );
}

function Tasks({
  title,
  courseId,
  tasks,
}: {
  title?: string;
  courseId: string;
  tasks: Task[];
}) {
  if (tasks.length === 0) return null;
  return (
    <div className="flex flex-col gap-2">
      {title && <h5 className="text-sm font-medium text-fg-muted">{title}</h5>}
      {tasks.map(({ suggestion }) => (
        <Suggestion
          key={suggestion.content.id}
          courseId={courseId}
          _suggestion={suggestion}
        />
      ))}
    </div>
  );
}
