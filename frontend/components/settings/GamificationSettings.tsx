import type { Gamification } from "@/__generated__/useUserSettingsQuery.graphql";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { EmptyState } from "@/components/ui/EmptyState";
import { ToggleOffOutlined } from "@mui/icons-material";
import { FormControlLabel, Radio, RadioGroup } from "@mui/material";
import { PlayerTypeCard } from "./PlayerTypeCard";
import { useUserSettings } from "./useUserSettings";

type Choice = Exclude<Gamification, "%future added value">;

const texts: Record<Choice, { label: string; description: string }> = {
  ADAPTIVE_GAMIFICATION_ENABLED: {
    label: "On, adapted to me",
    description: "Quests and widgets follow your player type and feedback.",
  },
  GAMIFICATION_ENABLED: {
    label: "On",
    description: "The same mix for everybody with this choice.",
  },
  ALL_GAMIFICATION_DISABLED: {
    label: "Off",
    description:
      "Game elements disappear, and other people no longer see you on leaderboards. What you have collected is kept.",
  },
};

export function GamificationSettings() {
  const { settings, save, isSaving } = useUserSettings();
  const { available, playerTypes, gamification } = useFeatures();

  if (!available) {
    return (
      <EmptyState
        title="Gamification is switched off"
        icon={<ToggleOffOutlined />}
      >
        The administrators do not use it at the moment.
      </EmptyState>
    );
  }

  // `playerTypes` is also false for users who have opted out; they get the
  // choice, and it counts as plain "on" if player types are not in use.
  const offersAdaptive = playerTypes || !gamification;
  const chosen = settings.gamification ?? "ADAPTIVE_GAMIFICATION_ENABLED";
  const value =
    chosen === "ADAPTIVE_GAMIFICATION_ENABLED" && !offersAdaptive
      ? "GAMIFICATION_ENABLED"
      : chosen;
  const choices = (Object.keys(texts) as Choice[]).filter(
    (choice) => choice !== "ADAPTIVE_GAMIFICATION_ENABLED" || offersAdaptive,
  );

  return (
    <div className="max-w-2xl">
      <p id="gamification-label" className="mb-3 text-fg-muted">
        Do you want points, levels, quests and other game elements?
      </p>
      <RadioGroup
        aria-labelledby="gamification-label"
        value={value}
        onChange={(event) =>
          save({ gamification: event.target.value as Choice })
        }
      >
        {choices.map((choice) => (
          <FormControlLabel
            key={choice}
            value={choice}
            disabled={isSaving}
            control={<Radio />}
            sx={{ alignItems: "flex-start", mr: 0, py: 0.5 }}
            label={
              <span className="block pt-2">
                <span className="block font-medium">{texts[choice].label}</span>
                <span className="block text-sm text-fg-muted">
                  {texts[choice].description}
                </span>
              </span>
            }
          />
        ))}
      </RadioGroup>
      {playerTypes && <PlayerTypeCard />}
    </div>
  );
}
