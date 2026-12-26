import type { SettingsEditorQuery } from "@/__generated__/SettingsEditorQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { Close, Search, SearchOff } from "@mui/icons-material";
import {
  Button,
  FormControlLabel,
  IconButton,
  InputAdornment,
  Switch,
  TextField,
} from "@mui/material";
import { useMemo, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import {
  allSettings,
  arrange,
  type Setting,
  type SettingValue,
  switchedOffBy,
} from "./catalogue";
import { SettingRow } from "./SettingRow";
import { isChanged, SettingsSection } from "./SettingsSection";

/**
 * Everything administrators can configure: for the whole installation, or with
 * a `courseId` what a course may decide for itself.
 */
export function SettingsEditor({ courseId }: { courseId?: string }) {
  const { adminSettings, publicSettings } =
    useLazyLoadQuery<SettingsEditorQuery>(
      graphql`
        query SettingsEditorQuery($courseId: UUID) {
          adminSettings(courseId: $courseId) {
            key
            category
            label
            description
            type
            options
            value
            defaultValue
            globalValue
            globalOffWins
            minimum
            maximum
            zeroMeansNoLimit
            maxLength
            overridableInCourse
            overriddenInCourse
            courseValueBySuperUserOnly
            pinnedByDeployment
          }
          publicSettings(courseId: $courseId) {
            key
            value
          }
        }
      `,
      { courseId },
      { fetchPolicy: "network-only" },
    );

  // Relay types JSON as text, but these are booleans, numbers and lists too.
  const settings = adminSettings as unknown as readonly Setting[];

  const [unavailable] = useState(() =>
    findUnavailable(settings, toMap(publicSettings)),
  );
  const [open, setOpen] = useState<readonly string[]>(() => [
    window.location.hash.slice(1),
  ]);
  const [search, setSearch] = useState("");
  const [onlyChanged, setOnlyChanged] = useState(false);

  // The title of the section counts too: "forum" finds all its settings.
  const searchTexts = useMemo(
    () =>
      new Map(
        arrange(settings).flatMap((section) =>
          allSettings(section).map(({ key, label, description }) => [
            key,
            `${section.title} ${label} ${description} ${key}`.toLowerCase(),
          ]),
        ),
      ),
    [settings],
  );

  const words = search.toLowerCase().split(/\s+/).filter(Boolean);
  const isFiltered = words.length > 0 || onlyChanged;
  const shown = settings.filter(
    (setting) =>
      words.every((word) => searchTexts.get(setting.key)?.includes(word)) &&
      (!onlyChanged || isChanged(setting, courseId)),
  );
  const sections = arrange(shown);

  const toggle = (id: string) =>
    setOpen(
      open.includes(id) ? open.filter((other) => other !== id) : [...open, id],
    );

  const renderSetting = (setting: Setting) => (
    <SettingRow
      key={setting.key}
      setting={setting}
      courseId={courseId}
      isUnavailable={unavailable.has(setting.key) && setting.value === true}
      switchedOffBy={switchedOffBy(setting, settings)?.label}
    />
  );

  return (
    <div className="flex max-w-4xl flex-col gap-3">
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1">
        <TextField
          size="small"
          placeholder="Search settings"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          sx={{ flex: "1 1 240px" }}
          slotProps={{
            htmlInput: { "aria-label": "Search settings" },
            input: {
              sx: { minHeight: "var(--mx-tap)" },
              startAdornment: (
                <InputAdornment position="start">
                  <Search />
                </InputAdornment>
              ),
              endAdornment: search && (
                <InputAdornment position="end">
                  <IconButton
                    edge="end"
                    aria-label="Clear the search"
                    onClick={() => setSearch("")}
                  >
                    <Close />
                  </IconButton>
                </InputAdornment>
              ),
            },
          }}
        />
        <FormControlLabel
          label={courseId ? "Only own values" : "Only changed"}
          control={
            <Switch
              checked={onlyChanged}
              onChange={(_, checked) => setOnlyChanged(checked)}
            />
          }
          sx={{ minHeight: "var(--mx-tap)", mr: 0 }}
        />
      </div>

      {sections.map((section) => (
        <SettingsSection
          key={section.id}
          section={section}
          courseId={courseId}
          isOpen={isFiltered || open.includes(section.id)}
          onToggle={isFiltered ? undefined : () => toggle(section.id)}
          showAll={isFiltered}
          renderSetting={renderSetting}
        />
      ))}

      {sections.length === 0 && (
        <EmptyState
          title={
            words.length > 0
              ? "No setting found"
              : courseId
                ? "This course has no own values"
                : "Nothing has been changed"
          }
          icon={<SearchOff />}
          action={
            <Button
              variant="outlined"
              onClick={() => {
                setSearch("");
                setOnlyChanged(false);
              }}
            >
              Show all settings
            </Button>
          }
        />
      )}
    </div>
  );
}

function toMap(settings: SettingsEditorQuery["response"]["publicSettings"]) {
  return new Map(
    settings.map(({ key, value }) => [key, value as unknown as SettingValue]),
  );
}

/**
 * Features that are on in the settings but cannot be used, for example because
 * no language model is configured. The server says so with a public value like
 * "ai.tutor.available" next to "ai.tutor.enabled".
 */
function findUnavailable(
  settings: readonly Setting[],
  publicValues: ReadonlyMap<string, SettingValue>,
) {
  return new Set(
    settings
      .filter(
        (setting) =>
          setting.value === true &&
          setting.key.endsWith(".enabled") &&
          publicValues.get(setting.key.replace(/enabled$/, "available")) ===
            false &&
          !switchedOffBy(setting, settings),
      )
      .map(({ key }) => key),
  );
}
