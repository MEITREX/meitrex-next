import { PageError } from "@/components/PageError";
import { EmptyState } from "@/components/ui/EmptyState";
import { PageHeader } from "@/components/ui/PageHeader";
import { Link, NotFoundError } from "@/src/navigation";
import {
  errorText,
  hasErrorCode,
  RequestError,
  serverErrors,
} from "@/src/request";
import { LockOutlined, SearchOff } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useRouteError } from "react-router";

/** Shown in place of a page that failed. */
export function RouteError() {
  const error = useRouteError();
  if (error instanceof NotFoundError) return <NotFoundPage />;
  if (hasErrorCode(error, "NOT_FOUND")) return <DeletedPage />;
  if (hasErrorCode(error, "NO_ACCESS")) return <NoAccessPage />;

  const isRequestError =
    error instanceof RequestError || serverErrors(error).length > 0;
  return (
    <PageError
      message={
        isRequestError
          ? errorText(error)
          : "This page could not be shown. If this happens again, please tell an administrator."
      }
      // Relay keeps the error of a failed query, so rendering the page again
      // would only throw it again.
      onRetry={() => window.location.reload()}
    />
  );
}

/** The address is right, but what it leads to is not there. */
function DeletedPage() {
  return (
    <main>
      <PageHeader title="Not found" back />
      <EmptyState
        title="This does not exist any more"
        icon={<SearchOff />}
        action={<DashboardButton />}
      >
        It was probably deleted, or the link is wrong.
      </EmptyState>
    </main>
  );
}

function NoAccessPage() {
  return (
    <main>
      <PageHeader title="No access" back />
      <EmptyState
        title="You can't open this page"
        icon={<LockOutlined />}
        action={<DashboardButton />}
      >
        You need other rights, or the course is not open to you.
      </EmptyState>
    </main>
  );
}

function DashboardButton() {
  return (
    <Button component={Link} href="/" variant="contained">
      Go to the dashboard
    </Button>
  );
}

export function NotFoundPage() {
  return (
    <main>
      <PageHeader title="Page not found" back />
      <EmptyState
        title="There is no page at this address"
        icon={<SearchOff />}
        action={<DashboardButton />}
      >
        The link may be old, or the address may contain a typing error.
      </EmptyState>
    </main>
  );
}
