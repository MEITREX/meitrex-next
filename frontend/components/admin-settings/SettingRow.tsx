import { useConfirmation } from "@/src/useConfirmation";
import {
  CheckCircleOutlined,
  ErrorOutlined,
  LockOutlined,
} from "@mui/icons-material";
import { Button, ToggleButton, ToggleButtonGroup } from "@mui/material";
import { type ReactNode, useId } from "react";
import {
  formatValue,
  isDefault,
  isFeatureSwitch,
  type Setting,
  type SettingValue,
} from "./catalogue";
import { SettingControl } from "./SettingControl";
import { useSettingActions } from "./useSettingActions";
import { useSettingsAccess } from "./useSettingsAccess";

export type SettingRowProps = {
  setting: Setting;
  /** Set on the settings page of a course. */
  courseId?: string;
  /** Switched on, but the deployment lacks what the feature needs. */
  isUnavailable: boolean;
  /** Name of the switch above this setting that is off. */
  switchedOffBy?: string;
};

/** One setting: name, description, control, and where its value comes from. */
export function SettingRow({
  setting,
  courseId,
  isUnavailable,
  switchedOffBy,
}: SettingRowProps) {
  const id = useId();
  const labelId = `${id}-label`;
  const descriptionId = `${id}-description`;
  const actions = useSettingActions(setting, courseId);
  const confirm = useConfirmation();
  const { isSuperUser } = useSettingsAccess();

  const { type, pinnedByDeployment: isPinned } = setting;
  const isLocked =
    Boolean(courseId) && setting.globalOffWins && setting.globalValue === false;
  const isForSuperUsers =
    Boolean(courseId) && setting.courseValueBySuperUserOnly && !isSuperUser;
  const isBoolean = type === "BOOLEAN";

  /** Turning a feature off for everybody deserves a second thought. */
  const mayChangeTo = async (value: SettingValue) =>
    courseId || value !== false || !isFeatureSwitch(setting)
      ? true
      : confirm({
          title: `Turn off "${setting.label}"?`,
          message: describeTurningOff(setting),
        });

  const save = async (value: SettingValue) => {
    if (await mayChangeTo(value)) actions.save(value);
  };
  const reset = async () => {
    if (await mayChangeTo(setting.defaultValue)) actions.reset();
  };

  const control = (
    <SettingControl
      setting={setting}
      labelledBy={labelId}
      describedBy={descriptionId}
      disabled={
        isPinned ||
        isLocked ||
        isForSuperUsers ||
        (Boolean(courseId) && !setting.overriddenInCourse)
      }
      isSaving={actions.isSaving}
      onEdit={actions.clearResult}
      onSave={save}
    />
  );

  return (
    <div className="flex flex-col gap-2.5 py-4">
      <div className="flex items-start justify-between gap-4">
        <div className="min-w-0">
          <div id={labelId} className="font-medium wrap-anywhere">
            {setting.label}
          </div>
          <p
            id={descriptionId}
            className="max-w-prose text-sm text-fg-muted wrap-anywhere"
          >
            {setting.description}
          </p>
        </div>
        {isBoolean && !courseId && <div className="-my-1.5">{control}</div>}
      </div>

      {courseId && !isPinned && !isLocked && !isForSuperUsers && (
        <CourseChoice
          setting={setting}
          labelledBy={labelId}
          isSaving={actions.isSaving}
          onSave={save}
          onReset={actions.reset}
        />
      )}
      {!isBoolean && <div className="max-w-xl">{control}</div>}

      <div className="flex flex-col gap-1 text-[13px]/[18px] text-fg-muted empty:hidden">
        {isPinned ? (
          <Note icon={<LockOutlined fontSize="inherit" />}>
            {isBoolean &&
              courseId &&
              `${formatValue(setting, setting.value)}. `}
            Fixed by the deployment. It can only be changed in the configuration
            of the server.
          </Note>
        ) : isLocked ? (
          <Note icon={<LockOutlined fontSize="inherit" />}>
            Off for the whole installation, so courses cannot switch it on.
          </Note>
        ) : isForSuperUsers ? (
          <Note icon={<LockOutlined fontSize="inherit" />}>
            {setting.overriddenInCourse
              ? "Set for this course by the administrators of MEITREX. Only they can change it."
              : "The global value. Only the administrators of MEITREX can set another one for this course; ask them if you need more."}
          </Note>
        ) : (
          !courseId &&
          !isDefault(setting) && (
            <div className="flex flex-wrap items-center gap-x-2">
              Changed. Default: {formatValue(setting, setting.defaultValue)}
              <Button
                size="small"
                disabled={actions.isSaving}
                onClick={reset}
                sx={{ px: 1 }}
              >
                Back to default
              </Button>
            </div>
          )
        )}
        {!courseId && setting.courseValueBySuperUserOnly && !isPinned && (
          <span>
            You can set another value for a single course, in the settings of
            that course. Its lecturers see it, but cannot change it.
          </span>
        )}
        {switchedOffBy && !isLocked && (
          <span>No effect while &quot;{switchedOffBy}&quot; is off.</span>
        )}
        {isUnavailable && !switchedOffBy && (
          <span className="text-warning">
            Switched on, but users do not see it: the deployment does not
            provide what it needs.
          </span>
        )}
      </div>

      <div role="status" className="text-sm empty:hidden">
        {actions.isSaved && (
          <span className="text-success">
            <Note icon={<CheckCircleOutlined fontSize="inherit" />}>Saved</Note>
          </span>
        )}
      </div>
      {actions.error && (
        <div role="alert" className="text-sm text-error">
          <Note icon={<ErrorOutlined fontSize="inherit" />}>
            {actions.error}
          </Note>
        </div>
      )}
    </div>
  );
}

/** For one course: follow the installation, or have an own value. */
function CourseChoice({
  setting,
  labelledBy,
  isSaving,
  onSave,
  onReset,
}: {
  setting: Setting;
  labelledBy: string;
  isSaving: boolean;
  onSave: (value: SettingValue) => void;
  onReset: () => void;
}) {
  const { type, value, globalValue, overriddenInCourse } = setting;
  const isBoolean = type === "BOOLEAN";
  const selected = !overriddenInCourse
    ? "global"
    : isBoolean
      ? String(value)
      : "own";

  const choose = (choice: string | null) => {
    if (isSaving || choice === null) return;
    if (choice === "global") onReset();
    // Keeps the value for now, which the control below can then change.
    else onSave(isBoolean ? choice === "true" : value);
  };

  return (
    <ToggleButtonGroup
      exclusive
      size="small"
      color="primary"
      aria-labelledby={labelledBy}
      value={selected}
      onChange={(_, choice) => choose(choice)}
      sx={{
        maxWidth: "100%",
        "& .MuiToggleButton-root": {
          minHeight: "var(--mx-tap)",
          px: 1.75,
          textTransform: "none",
        },
      }}
    >
      <ToggleButton value="global">
        Use the global value ({formatValue(setting, globalValue)})
      </ToggleButton>
      {isBoolean
        ? [
            <ToggleButton key="on" value="true">
              On
            </ToggleButton>,
            <ToggleButton key="off" value="false">
              Off
            </ToggleButton>,
          ]
        : [
            <ToggleButton key="own" value="own">
              Own value
            </ToggleButton>,
          ]}
    </ToggleButtonGroup>
  );
}

function Note({ icon, children }: { icon: ReactNode; children: ReactNode }) {
  return (
    <span className="flex items-start gap-1.5">
      <span className="mt-px flex text-base">{icon}</span>
      <span className="min-w-0">{children}</span>
    </span>
  );
}

function describeTurningOff({ globalOffWins, overridableInCourse }: Setting) {
  const effect = !overridableInCourse
    ? "It will be off for everybody."
    : globalOffWins
      ? "It will be off in every course, also in courses that have switched it on."
      : "It will be off in every course that has no value of its own.";
  return `${effect} You can turn it on again at any time.`;
}
