import type { UserSearchQuery } from "@/__generated__/UserSearchQuery.graphql";
import { EmptyState } from "@/components/ui/EmptyState";
import { ErrorState } from "@/components/ui/ErrorState";
import { errorText, executeOnce } from "@/src/request";
import { SearchOff } from "@mui/icons-material";
import { Button, TextField } from "@mui/material";
import { useRef, useState } from "react";
import { graphql, useRelayEnvironment } from "react-relay";
import { type Account, UserAccount } from "./UserAccount";

type Result =
  | { status: "found"; account: Account; number: number }
  | { status: "nobody"; entry: string }
  | { status: "failed"; message: string };

/**
 * Finds one person by an exact entry. There is no list of all users on purpose,
 * and the entry stays out of the address, as it can be an e-mail address.
 */
export function UserSearch() {
  const environment = useRelayEnvironment();
  const [entry, setEntry] = useState("");
  const [isSearching, setIsSearching] = useState(false);
  const [result, setResult] = useState<Result>();
  const latest = useRef(0);
  const trimmed = entry.trim();

  async function search() {
    const number = ++latest.current;
    setIsSearching(true);
    const next = await executeOnce<UserSearchQuery>(
      environment,
      graphql`
        query UserSearchQuery($entry: String!) {
          findUserAccount(entry: $entry) {
            id
            user {
              id
              userName
              firstName
              lastName
              nickname
            }
            numberOfCourses
            soleAdministratorOf {
              id
              title
            }
            deletedAt
          }
          currentUserInfo {
            id
          }
        }
      `,
      { entry: trimmed },
    ).then(
      ({ findUserAccount, currentUserInfo }): Result =>
        findUserAccount
          ? {
              status: "found",
              number,
              account: {
                ...findUserAccount,
                isSelf: findUserAccount.id === currentUserInfo.id,
              },
            }
          : { status: "nobody", entry: trimmed },
      (error: unknown): Result => ({
        status: "failed",
        message: errorText(error),
      }),
    );
    if (number !== latest.current) return;
    setResult(next);
    setIsSearching(false);
  }

  return (
    <div className="flex max-w-3xl flex-col gap-5">
      <form
        className="flex flex-wrap items-start gap-3"
        onSubmit={(event) => {
          event.preventDefault();
          if (trimmed) void search();
        }}
      >
        <TextField
          label="User name, e-mail address or id"
          helperText="Enter it in full; parts of it are not found."
          value={entry}
          onChange={(event) => setEntry(event.target.value)}
          autoComplete="off"
          sx={{ flex: "1 1 260px" }}
          slotProps={{
            htmlInput: { autoCapitalize: "none", spellCheck: false },
          }}
        />
        <Button
          type="submit"
          variant="contained"
          loading={isSearching}
          disabled={!trimmed}
          sx={{ minHeight: 56, "@media (max-width: 479px)": { width: "100%" } }}
        >
          Find
        </Button>
      </form>

      <div aria-live="polite">
        {result?.status === "found" && (
          <UserAccount
            // A new search shows the account anew, also the same one.
            key={result.number}
            account={result.account}
          />
        )}
        {result?.status === "nobody" && (
          <EmptyState title="Nobody found" icon={<SearchOff />}>
            <span className="wrap-anywhere">
              There is neither an account nor data for &quot;{result.entry}
              &quot;. If the account no longer exists, only its id is found.
            </span>
          </EmptyState>
        )}
        {result?.status === "failed" && (
          <ErrorState message={result.message} onRetry={() => void search()} />
        )}
      </div>
    </div>
  );
}
