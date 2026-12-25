import { Slider } from "@mui/material";
import { useId } from "react";

/** Chooses 0 to 100 points in steps of five. */
export function PointsSlider({
  label,
  value,
  onChange,
}: {
  label: string;
  value: number;
  onChange: (value: number) => void;
}) {
  const id = useId();
  return (
    <div className="w-full px-2 sm:w-96">
      <div id={id} className="-ml-2 text-[13px]/[18px] text-fg-muted">
        {label}
      </div>
      <Slider
        aria-labelledby={id}
        step={5}
        marks={[
          { value: 10, label: "Low" },
          { value: 50, label: "Medium" },
          { value: 90, label: "High" },
        ]}
        min={0}
        max={100}
        valueLabelDisplay="auto"
        value={value}
        onChange={(_, value) => onChange(value as number)}
      />
    </div>
  );
}
