import type { WidgetApiSettingsMutation } from "@/__generated__/WidgetApiSettingsMutation.graphql";
import { widgetApiSettingsMutation } from "@/components/widgets/api/WidgetApi";
import { Tune } from "@mui/icons-material";
import {
  Button,
  Popover,
  ToggleButton,
  ToggleButtonGroup,
} from "@mui/material";
import { useId, useState } from "react";
import { useMutation } from "react-relay";

/** How many widgets a user sees, and how often others are chosen. */
export default function WidgetSettings({
  numWidgets,
  refreshInterval,
  onSaved,
}: {
  numWidgets: number;
  /** Hours */
  refreshInterval: number;
  onSaved: () => void;
}) {
  const [anchor, setAnchor] = useState<HTMLElement | null>(null);
  const [hasFailed, setFailed] = useState(false);
  const [changeSettings, isSaving] = useMutation<WidgetApiSettingsMutation>(
    widgetApiSettingsMutation,
  );

  const save = (
    change: Partial<
      WidgetApiSettingsMutation["variables"]["widgetSettingsInput"]
    >,
  ) => {
    setFailed(false);
    changeSettings({
      variables: {
        widgetSettingsInput: {
          numberOfRecommendations: numWidgets,
          recommendationRefreshInterval: refreshInterval,
          ...change,
        },
      },
      onCompleted: onSaved,
      onError: () => setFailed(true),
    });
  };

  return (
    <>
      <Button
        size="small"
        color="inherit"
        startIcon={<Tune />}
        aria-haspopup="dialog"
        onClick={(event) => setAnchor(event.currentTarget)}
        sx={{ color: "text.secondary" }}
      >
        Widgets
      </Button>
      <Popover
        open={anchor !== null}
        anchorEl={anchor}
        onClose={() => setAnchor(null)}
        anchorOrigin={{ vertical: "bottom", horizontal: "right" }}
        transformOrigin={{ vertical: "top", horizontal: "right" }}
        slotProps={{
          paper: { role: "dialog", "aria-label": "Settings for widgets" },
        }}
      >
        <div className="flex w-80 max-w-full flex-col gap-4 p-4">
          <Choice
            label="Number of widgets"
            value={numWidgets}
            options={[0, 2, 4]}
            format={(value) => (value === 0 ? "None" : String(value))}
            disabled={isSaving}
            onChange={(value) => save({ numberOfRecommendations: value })}
          />
          <Choice
            label="Choose new widgets every"
            value={refreshInterval}
            options={[6, 12, 24]}
            format={(value) => `${value} hours`}
            disabled={isSaving}
            onChange={(value) => save({ recommendationRefreshInterval: value })}
          />
          {hasFailed && (
            <p role="alert" className="text-sm text-error">
              This could not be saved. Try again later.
            </p>
          )}
        </div>
      </Popover>
    </>
  );
}

function Choice({
  label,
  value,
  options,
  format,
  disabled,
  onChange,
}: {
  label: string;
  value: number;
  options: number[];
  format: (value: number) => string;
  disabled: boolean;
  onChange: (value: number) => void;
}) {
  const id = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <span id={id} className="text-sm font-medium">
        {label}
      </span>
      <ToggleButtonGroup
        exclusive
        fullWidth
        size="small"
        color="primary"
        aria-labelledby={id}
        value={value}
        disabled={disabled}
        onChange={(_, selected: number | null) =>
          selected !== null && onChange(selected)
        }
      >
        {options.map((option) => (
          <ToggleButton
            key={option}
            value={option}
            sx={{ minHeight: "var(--mx-tap)", textTransform: "none" }}
          >
            {format(option)}
          </ToggleButton>
        ))}
      </ToggleButtonGroup>
    </div>
  );
}
