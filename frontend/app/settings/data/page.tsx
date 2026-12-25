import type { pageOwnDataQuery } from "@/__generated__/pageOwnDataQuery.graphql";
import { DeleteOwnAccount } from "@/components/settings/DeleteOwnAccount";
import { CONTACT_ADDRESS } from "@/src/contact";
import { Link } from "@/src/navigation";
import { usePublicSettings } from "@/src/publicSettings";
import { graphql, useLazyLoadQuery } from "react-relay";

const linkClasses = "text-primary underline wrap-anywhere";

export default function OwnDataPage() {
  const { currentUserInfo } = useLazyLoadQuery<pageOwnDataQuery>(
    graphql`
      query pageOwnDataQuery {
        currentUserInfo {
          id
          userName
          realmRoles
        }
      }
    `,
    {},
  );
  const canDelete = usePublicSettings().isOn("user.self-deletion");

  return (
    <div className="flex max-w-prose flex-col gap-8">
      <section className="flex flex-col gap-3">
        <h2 className="text-[19px]/6 font-medium">What MEITREX stores</h2>
        <p>
          MEITREX stores what you do in your courses, such as progress, answers,
          submissions, grades and forum posts, and also your points, your chats
          with the tutor and your settings. Your name comes from the account you
          sign in with. The{" "}
          <Link href="/privacy" className={linkClasses}>
            privacy policy
          </Link>{" "}
          has the details.
        </p>
      </section>
      <section className="flex flex-col gap-3">
        <h2 className="text-[19px]/6 font-medium">Delete my account</h2>
        {currentUserInfo.realmRoles.includes("SUPER_USER") ? (
          <p>
            You are an administrator of the installation. Only another one can
            delete your account, so that one always remains.
          </p>
        ) : canDelete ? (
          <DeleteOwnAccount userName={currentUserInfo.userName} />
        ) : (
          <p>
            To have your account and your data deleted, write to{" "}
            <a href={`mailto:${CONTACT_ADDRESS}`} className={linkClasses}>
              {CONTACT_ADDRESS}
            </a>{" "}
            and give your user name, {currentUserInfo.userName}.
          </p>
        )}
      </section>
    </div>
  );
}
