import type { DeleteOwnAccountCoursesQuery } from "@/__generated__/DeleteOwnAccountCoursesQuery.graphql";
import type { DeleteOwnAccountMutation } from "@/__generated__/DeleteOwnAccountMutation.graphql";
import { useSignOutDeletedUser } from "@/components/shell/useSignOut";
import { CourseLinks } from "@/components/user-deletion/CourseLinks";
import { DeletionDialog } from "@/components/user-deletion/DeletionDialog";
import { setDeletingOwnAccount } from "@/src/farewell";
import {
  errorText,
  executeOnce,
  hasErrorCode,
  useRequest,
} from "@/src/request";
import { Alert, Button } from "@mui/material";
import { type ReactNode, useState } from "react";
import { graphql, useRelayEnvironment } from "react-relay";
import type { IEnvironment } from "relay-runtime";

type Course = { readonly id: string; readonly title: string };

export function DeleteOwnAccount({ userName }: { userName: string }) {
  const environment = useRelayEnvironment();
  const signOut = useSignOutDeletedUser();
  const [isAsking, setIsAsking] = useState(false);
  const [problem, setProblem] = useState<ReactNode>();
  const [isWorking, setIsWorking] = useState(false);
  const [deleteAccount] = useRequest<DeleteOwnAccountMutation>(graphql`
    mutation DeleteOwnAccountMutation {
      deleteMyAccount {
        accountDeleted
      }
    }
  `);

  async function handleDelete() {
    setIsWorking(true);
    setDeletingOwnAccount(true);
    try {
      const { deleteMyAccount } = await deleteAccount({});
      signOut(
        deleteMyAccount.accountDeleted ? "accountDeleted" : "dataDeleted",
      );
    } catch (error) {
      setDeletingOwnAccount(false);
      if (hasErrorCode(error, "SOLE_COURSE_ADMINISTRATOR")) {
        const courses = await loadSoleCourses(environment).catch(() => []);
        setProblem(<SoleAdministrator courses={courses} />);
        setIsAsking(false);
      } else {
        setProblem(errorText(error));
      }
      setIsWorking(false);
    }
  }

  return (
    <>
      <p>
        This deletes everything you have done in MEITREX, for good. To leave
        only one course, open it and choose &quot;Leave course&quot;.
      </p>
      {problem && !isAsking && <Alert severity="warning">{problem}</Alert>}
      <Button
        variant="outlined"
        color="error"
        sx={{ alignSelf: "flex-start" }}
        onClick={() => {
          setProblem(undefined);
          setIsAsking(true);
        }}
      >
        Delete my account
      </Button>
      {isAsking && (
        <DeletionDialog
          title="Delete my account"
          isSelf
          confirmation={userName}
          confirmationLabel={`Type your user name "${userName}"`}
          confirmText="Delete my account"
          error={problem}
          isDeleting={isWorking}
          onConfirm={() => void handleDelete()}
          onClose={() => {
            setIsAsking(false);
            setProblem(undefined);
          }}
        />
      )}
    </>
  );
}

function SoleAdministrator({ courses }: { courses: readonly Course[] }) {
  return (
    <>
      <p>
        Your account was not deleted, because you are the only administrator of{" "}
        {courses.length === 1 ? "a course" : "some courses"}. Make somebody else
        an administrator first, or delete the course.
      </p>
      <CourseLinks courses={courses} />
    </>
  );
}

/** The courses that have no administrator besides the current user. */
async function loadSoleCourses(environment: IEnvironment): Promise<Course[]> {
  const { currentUserInfo } = await executeOnce<DeleteOwnAccountCoursesQuery>(
    environment,
    graphql`
      query DeleteOwnAccountCoursesQuery {
        currentUserInfo {
          id
          courseMemberships {
            role
            course {
              id
              title
              memberships {
                role
              }
            }
          }
        }
      }
    `,
    {},
  );
  return currentUserInfo.courseMemberships
    .filter(({ role }) => role === "ADMINISTRATOR")
    .map(({ course }) => course)
    .filter(
      ({ memberships }) =>
        memberships.filter(({ role }) => role === "ADMINISTRATOR").length === 1,
    );
}
