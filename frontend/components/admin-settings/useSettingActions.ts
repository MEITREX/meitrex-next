import type { useSettingActionsResetMutation } from "@/__generated__/useSettingActionsResetMutation.graphql";
import type { useSettingActionsUpdateMutation } from "@/__generated__/useSettingActionsUpdateMutation.graphql";
import { useState } from "react";
import { refreshFeatures } from "@/components/gamification-guard/useFeatures";
import { graphql, useMutation, useRelayEnvironment } from "react-relay";
import type { RecordProxy, RecordSourceProxy } from "relay-runtime";
import type { Setting, SettingValue } from "./catalogue";
import { errorText, serverErrors } from "@/src/request";

/** Saves one setting, for the installation or for one course. */
export function useSettingActions(setting: Setting, courseId?: string) {
  const [update, isUpdating] = useMutation<useSettingActionsUpdateMutation>(
    graphql`
      mutation useSettingActionsUpdateMutation(
        $key: String!
        $value: JSON!
        $courseId: UUID
      ) {
        updateSetting(key: $key, value: $value, courseId: $courseId) {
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
      }
    `,
  );
  const [reset, isResetting] = useMutation<useSettingActionsResetMutation>(
    graphql`
      mutation useSettingActionsResetMutation($key: String!, $courseId: UUID) {
        resetSetting(key: $key, courseId: $courseId) {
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
      }
    `,
  );

  const environment = useRelayEnvironment();
  const [error, setError] = useState<string>();
  const [isSaved, setSaved] = useState(false);

  const start = () => {
    setError(undefined);
    setSaved(false);
  };
  const onError = (problem: Error) => setError(explain(problem));
  const onCompleted = () => {
    setSaved(true);
    // The navigation follows at once. If this fails, it does so later.
    refreshFeatures(environment, courseId).catch(() => {});
  };

  return {
    error,
    isSaved,
    isSaving: isUpdating || isResetting,
    /** Takes back "Saved" or the error, once the user edits again. */
    clearResult: start,
    save(value: SettingValue) {
      start();
      update({
        variables: {
          key: setting.key,
          // Relay types JSON as text here, but passes on any value.
          value: value as unknown as string,
          courseId,
        },
        updater(store) {
          const changed = store.getRootField("updateSetting");
          if (changed) applyChange(store, changed, courseId);
        },
        onError,
        onCompleted,
      });
    },
    reset() {
      start();
      reset({
        variables: { key: setting.key, courseId },
        updater(store) {
          const changed = store.getRootField("resetSetting");
          if (changed) applyChange(store, changed, courseId);
        },
        onError,
        onCompleted,
      });
    },
  };
}

/** Settings have no id, so Relay cannot match the answer with the lists. */
function applyChange(
  // Relay has this method, but its types do not.
  store: RecordSourceProxy & { invalidateStore?: () => void },
  changed: RecordProxy,
  courseId?: string,
) {
  const key = changed.getValue("key");
  const find = (field: string) =>
    store
      .getRoot()
      .getLinkedRecords(field, courseId ? { courseId } : {})
      ?.find((record) => record?.getValue("key") === key);

  find("adminSettings")?.copyFieldsFrom(changed);
  find("publicSettings")?.setValue(changed.getValue("value"), "value");
  // Other pages have asked the server which features are on.
  store.invalidateStore?.();
}

/** The controls check values too, so the server rarely refuses one. */
function explain(error: Error) {
  const isRejectedValue = serverErrors(error).some(
    ({ message, extensions }) =>
      extensions?.exception === "InvalidInputException" &&
      message.includes("not a valid value"),
  );
  return isRejectedValue
    ? "The server does not accept this value."
    : errorText(error);
}
