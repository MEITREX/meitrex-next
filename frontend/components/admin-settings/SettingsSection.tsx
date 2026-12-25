import { ExpandMore } from "@mui/icons-material";
import { type ReactNode, useId, useState } from "react";
import {
  allSettings,
  isDefault,
  type Setting,
  type SettingGroup,
  type SettingSection,
} from "./catalogue";

type SectionProps = {
  section: SettingSection;
  courseId?: string;
  isOpen: boolean;
  /** Missing while a search keeps all sections open. */
  onToggle?: () => void;
  /** Search results: show everything instead of hiding it in groups. */
  showAll: boolean;
  renderSetting: (setting: Setting) => ReactNode;
};

export function SettingsSection({
  section,
  courseId,
  isOpen,
  onToggle,
  showAll,
  renderSetting,
}: SectionProps) {
  const { toggle, settings, groups } = section;
  const all = allSettings(section);
  const isOff = toggle?.value === false;

  return (
    <Disclosure
      id={section.id}
      title={section.title}
      description={section.description}
      status={
        <>
          {isOff && (
            <span className="rounded-full bg-surface-muted px-2 py-0.5 text-xs font-medium text-fg-muted">
              Off
            </span>
          )}
          <span className="max-sm:hidden">{summarize(all, courseId)}</span>
        </>
      }
      isOpen={isOpen}
      onToggle={onToggle}
    >
      <div className="divide-y divide-line border-t border-line">
        {toggle && renderSetting(toggle)}
        {settings.map(renderSetting)}
        {groups.map((group) => (
          <Group
            key={group.id}
            group={group}
            courseId={courseId}
            showAll={showAll}
            renderSetting={renderSetting}
          />
        ))}
      </div>
    </Disclosure>
  );
}

function Group({
  group: { title, toggle, settings },
  courseId,
  showAll,
  renderSetting,
}: Pick<SectionProps, "courseId" | "showAll" | "renderSetting"> & {
  group: SettingGroup;
}) {
  const [isExpanded, setExpanded] = useState(false);
  const listId = useId();
  const isOpen = isExpanded || showAll;

  return (
    <div>
      {toggle && renderSetting(toggle)}
      {!showAll && settings.length > 0 && (
        <button
          type="button"
          aria-expanded={isOpen}
          aria-controls={listId}
          onClick={() => setExpanded(!isExpanded)}
          className={`flex min-h-tap w-full items-center gap-2 rounded-control text-left hover:bg-surface-hover ${
            toggle ? "-mt-2 mb-2 text-sm text-fg-muted" : "my-2 font-medium"
          }`}
        >
          <Chevron isOpen={isOpen} />
          <span className="min-w-0 grow">
            {toggle ? `Details of "${title}"` : title}
          </span>
          <span className="flex-none text-[13px] font-normal text-fg-muted">
            {summarize(settings, courseId)}
          </span>
        </button>
      )}
      {showAll && !toggle && settings.length > 0 && (
        <h3 className="pt-4 text-sm font-medium text-fg-muted">{title}</h3>
      )}
      <div
        id={listId}
        hidden={!isOpen}
        className="mb-3 divide-y divide-line border-l-2 border-line-strong pl-4 empty:hidden"
      >
        {isOpen && settings.map(renderSetting)}
      </div>
    </div>
  );
}

/** Card with a header that opens and closes it, if `onToggle` is set. */
export function Disclosure({
  id,
  title,
  description,
  status,
  isOpen,
  onToggle,
  children,
}: {
  id: string;
  title: string;
  description?: string;
  status?: ReactNode;
  isOpen: boolean;
  onToggle?: () => void;
  children: ReactNode;
}) {
  const header = (
    <>
      <span className="min-w-0 grow">
        <span className="block text-base font-medium">{title}</span>
        {description && (
          <span className="block text-sm text-fg-muted">{description}</span>
        )}
      </span>
      {status && (
        <span className="flex flex-none items-center gap-3 text-[13px] text-fg-muted">
          {status}
        </span>
      )}
    </>
  );
  const headerClasses =
    "flex min-h-18 w-full items-center gap-3 px-3 py-3 text-left sm:px-4";

  return (
    <section id={id} className="rounded-card border border-line-strong">
      <h2>
        {onToggle ? (
          <button
            type="button"
            aria-expanded={isOpen}
            aria-controls={`${id}-content`}
            onClick={onToggle}
            className={`${headerClasses} hover:bg-surface-hover ${
              isOpen ? "rounded-t-card" : "rounded-card"
            }`}
          >
            <Chevron isOpen={isOpen} />
            {header}
          </button>
        ) : (
          <span className={headerClasses}>{header}</span>
        )}
      </h2>
      <div id={`${id}-content`} hidden={!isOpen} className="px-4 pb-2 sm:px-5">
        {isOpen && children}
      </div>
    </section>
  );
}

function Chevron({ isOpen }: { isOpen: boolean }) {
  return (
    <ExpandMore
      sx={{ color: "text.secondary", rotate: isOpen ? "180deg" : undefined }}
    />
  );
}

export function isChanged(setting: Setting, courseId?: string) {
  return courseId ? setting.overriddenInCourse : !isDefault(setting);
}

function summarize(settings: readonly Setting[], courseId?: string) {
  const changed = settings.filter((setting) =>
    isChanged(setting, courseId),
  ).length;
  const total =
    settings.length === 1 ? "1 setting" : `${settings.length} settings`;
  return changed > 0 ? `${total}, ${changed} changed` : total;
}
