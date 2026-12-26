import type { useUserSettingsMutation } from "@/__generated__/useUserSettingsMutation.graphql";
import type { useUserSettingsQuery } from "@/__generated__/useUserSettingsQuery.graphql";
import { errorText } from "@/src/request";
import toast from "react-hot-toast";
import { graphql, useLazyLoadQuery, useMutation } from "react-relay";

type SettingsInput = useUserSettingsMutation["variables"]["input"];

/** What the signed-in user has chosen, and a function to change it. */
export function useUserSettings() {
  const { currentUserInfo, findUserSettings } =
    useLazyLoadQuery<useUserSettingsQuery>(
      graphql`
        query useUserSettingsQuery {
          currentUserInfo {
            id
          }
          findUserSettings {
            gamification
            notification {
              gamification
              lecture
              mention
              reply
              grade
            }
          }
        }
      `,
      {},
      { fetchPolicy: "store-and-network" },
    );

  const [commit, isSaving] = useMutation<useUserSettingsMutation>(graphql`
    mutation useUserSettingsMutation($userId: UUID!, $input: SettingsInput!) {
      updateSettings(userId: $userId, input: $input) {
        gamification
        notification {
          gamification
          lecture
          mention
          reply
          grade
        }
      }
    }
  `);

  function save(input: SettingsInput) {
    commit({
      variables: { userId: currentUserInfo.id, input },
      updater(store) {
        const settings = store.getRootField("updateSettings");
        if (!settings) return;
        // While gamification is off the server sends empty inventories, quests
        // and levels, so everything loaded before has to be loaded again.
        if (input.gamification) store.invalidateStore();
        store.getRoot().setLinkedRecord(settings, "findUserSettings");
      },
      onError: (error) => void toast.error(errorText(error)),
      onCompleted: () => void toast.success("Saved"),
    });
  }

  return { settings: findUserSettings, save, isSaving };
}
