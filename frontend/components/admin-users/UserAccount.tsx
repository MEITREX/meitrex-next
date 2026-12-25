import type { UserAccountDeleteMutation } from "@/__generated__/UserAccountDeleteMutation.graphql";
import type { UserSearchQuery$data } from "@/__generated__/UserSearchQuery.graphql";
import { CourseLinks } from "@/components/user-deletion/CourseLinks";
import { DeletionDialog } from "@/components/user-deletion/DeletionDialog";
import { errorText, useRequest } from "@/src/request";
import { DeleteOutlined } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import dayjs from "dayjs";
import { type ReactNode, useState } from "react";
import { graphql } from "react-relay";

export type Account = NonNullable<UserSearchQuery$data["findUserAccount"]> & {
  isSelf: boolean;
};

/** What the installation knows about one person, and the way to delete it. */
export function UserAccount({ account }: { account: Account }) {
  const { id, user, numberOfCourses, soleAdministratorOf, deletedAt, isSelf } =
    account;
  const [isAsking, setIsAsking] = useState(false);
  const [problem, setProblem] = useState<string>();
  const [deletion, setDeletion] = useState<{ accountDeleted: boolean }>();
  const [deleteUser, isDeleting] = useRequest<UserAccountDeleteMutation>(
    graphql`
      mutation UserAccountDeleteMutation($userId: UUID!) {
        deleteUser(userId: $userId) {
          accountDeleted
        }
      }
    `,
  );

  const name =
    user &&
    ([user.firstName, user.lastName].filter(Boolean).join(" ") ||
      user.userName);

  async function handleDelete() {
    setProblem(undefined);
    try {
      const answer = await deleteUser({ userId: id });
      setDeletion(answer.deleteUser);
      setIsAsking(false);
    } catch (error) {
      setProblem(errorText(error));
    }
  }

  if (deletion) {
    return <Deleted name={name} hadAccount={!!user} {...deletion} />;
  }

  return (
    <section className="rounded-card border border-line-strong p-4 sm:p-5">
      <h2 className="text-[19px]/6 font-medium wrap-anywhere">
        {name ?? "No account any more"}
      </h2>
      <dl className="mt-3 grid grid-cols-1 gap-x-6 gap-y-2 sm:grid-cols-[max-content_minmax(0,1fr)]">
        {user && <Detail label="User name">{user.userName}</Detail>}
        {user?.nickname && <Detail label="Nickname">{user.nickname}</Detail>}
        <Detail label="Id">
          <span className="font-mono text-sm">{id}</span>
        </Detail>
        <Detail label="Account">
          {user
            ? "Exists"
            : deletedAt
              ? "Deleted"
              : "Deleted in the user directory. MEITREX still has data of this person."}
        </Detail>
        <Detail label="Courses">
          {numberOfCourses === 0 ? "None" : numberOfCourses}
        </Detail>
      </dl>

      {soleAdministratorOf.length > 0 && (
        <Alert severity="warning" sx={{ mt: 2 }}>
          <p>
            {soleAdministratorOf.length === 1
              ? "This course has no other administrator. Without this person only administrators of the installation can manage it:"
              : "These courses have no other administrator. Without this person only administrators of the installation can manage them:"}
          </p>
          <CourseLinks courses={soleAdministratorOf} />
        </Alert>
      )}
      {deletedAt ? (
        <Alert severity="info" sx={{ mt: 2 }}>
          The deletion of this data began on{" "}
          {dayjs(deletedAt).format("D MMM YYYY, HH:mm")}. MEITREX finishes this
          by itself within about a day. Until then nobody can sign in with this
          account.
        </Alert>
      ) : isSelf ? (
        <p className="mt-4 text-fg-muted">
          This is your own account. Only another administrator of the
          installation can delete it.
        </p>
      ) : (
        <Button
          variant="outlined"
          color="error"
          startIcon={<DeleteOutlined />}
          sx={{ mt: 2 }}
          onClick={() => {
            setProblem(undefined);
            setIsAsking(true);
          }}
        >
          Delete user
        </Button>
      )}

      {isAsking && (
        <DeletionDialog
          title={name ? `Delete ${name}` : "Delete the data of this person"}
          intro={
            soleAdministratorOf.length > 0 && (
              <Alert severity="warning">
                {soleAdministratorOf.length === 1
                  ? `The course "${soleAdministratorOf[0].title}" loses its only administrator.`
                  : `${soleAdministratorOf.length} courses lose their only administrator.`}
              </Alert>
            )
          }
          confirmation={user?.userName ?? "delete"}
          confirmationLabel={
            user ? `Type the user name "${user.userName}"` : 'Type "delete"'
          }
          confirmText="Delete user"
          error={problem}
          isDeleting={isDeleting}
          onConfirm={() => void handleDelete()}
          onClose={() => setIsAsking(false)}
        />
      )}
    </section>
  );
}

function Detail({ label, children }: { label: string; children: ReactNode }) {
  return (
    <div className="sm:contents">
      <dt className="text-fg-muted">{label}</dt>
      <dd className="m-0 wrap-anywhere">{children}</dd>
    </div>
  );
}

function Deleted({
  name,
  hadAccount,
  accountDeleted,
}: {
  name: string | null | undefined;
  hadAccount: boolean;
  accountDeleted: boolean;
}) {
  const whose = name ? `The data of ${name}` : "The data";
  const removal = `${whose} is being removed now, which can take a few minutes.`;

  if (accountDeleted || !hadAccount) {
    return (
      <Alert severity="success">
        {removal}
        {accountDeleted && " The account has been deleted as well."}
      </Alert>
    );
  }
  return (
    <Alert severity="warning">
      <p className="font-medium">The account itself still exists</p>
      <p>
        {removal} MEITREX may not delete accounts here, so please delete it in
        the user directory of your university too. Otherwise this person can
        sign in again after about a day and starts from scratch.
      </p>
    </Alert>
  );
}
