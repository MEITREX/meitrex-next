import type { publicSettingsQuery } from "@/__generated__/publicSettingsQuery.graphql";
import { useMemo } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

/**
 * Everything that decides what to show. It is one query, so that pages load it
 * once however many parts of them ask.
 */
export const settingsQuery = graphql`
  query publicSettingsQuery($courseId: UUID) {
    publicSettings(courseId: $courseId) {
      key
      value
    }
    findUserSettings {
      gamification
    }
  }
`;

export type PublicSettings = {
  /** Whether a switch is on. */
  isOn: (key: string) => boolean;
  number: (key: string) => number | undefined;
  /** The entries of a setting such as "pdf, pptx"; empty if it is blank. */
  list: (key: string) => string[];
};

/**
 * The settings of the administrators. Pass the course id on course pages,
 * because courses can have their own values. Suspends on the first call; later
 * calls read the Relay store. For gamification use `useFeatures`, which also
 * knows what the user has chosen.
 */
export function usePublicSettings(courseId?: string): PublicSettings {
  const { publicSettings } = useLazyLoadQuery<publicSettingsQuery>(
    settingsQuery,
    { courseId },
  );

  return useMemo(() => {
    // Relay types JSON as string, but it can be anything
    const values = new Map<string, unknown>(
      publicSettings.map(({ key, value }) => [key, value]),
    );
    return {
      isOn: (key) => values.get(key) === true,
      number: (key) => {
        const value = values.get(key);
        return typeof value === "number" ? value : undefined;
      },
      list: (key) =>
        String(values.get(key) ?? "")
          .split(/[\s,;]+/)
          .map((entry) => entry.replace(/^\./, "").toLowerCase())
          .filter(Boolean),
    };
  }, [publicSettings]);
}
