import type { pageNicknameSettingsQuery } from "@/__generated__/pageNicknameSettingsQuery.graphql";
import { NicknameForm } from "@/components/settings/NicknameForm";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function NicknameSettingsPage() {
  const { currentUserInfo } = useLazyLoadQuery<pageNicknameSettingsQuery>(
    graphql`
      query pageNicknameSettingsQuery {
        currentUserInfo {
          id
          nickname
        }
      }
    `,
    {},
  );
  return <NicknameForm nickname={currentUserInfo.nickname} />;
}
