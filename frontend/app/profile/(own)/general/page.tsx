import type { pageOwnProfileGeneralQuery } from "@/__generated__/pageOwnProfileGeneralQuery.graphql";
import { NicknameForm } from "@/components/settings/NicknameForm";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function GeneralPage() {
  const { currentUserInfo } = useLazyLoadQuery<pageOwnProfileGeneralQuery>(
    graphql`
      query pageOwnProfileGeneralQuery {
        currentUserInfo {
          id
          firstName
          lastName
          userName
          nickname
        }
      }
    `,
    {},
  );
  const { firstName, lastName, userName, nickname } = currentUserInfo;

  return (
    <div className="grid gap-8 lg:grid-cols-2">
      <section>
        <h3 className="mb-3 text-[19px]/6 font-medium">Account</h3>
        <dl className="m-0 grid grid-cols-[auto_minmax(0,1fr)] gap-x-6 gap-y-2 wrap-anywhere">
          <dt className="text-fg-muted">First name</dt>
          <dd className="m-0">{firstName}</dd>
          <dt className="text-fg-muted">Last name</dt>
          <dd className="m-0">{lastName}</dd>
          <dt className="text-fg-muted">User name</dt>
          <dd className="m-0">{userName}</dd>
        </dl>
        <p className="mt-3 text-sm text-fg-muted">
          These come from your sign-in account and cannot be changed here.
        </p>
      </section>
      <section>
        <h3 className="mb-3 text-[19px]/6 font-medium">Nickname</h3>
        <NicknameForm nickname={nickname} />
      </section>
    </div>
  );
}
