import type { GitAccessPanelCredentialMutation } from "@/__generated__/GitAccessPanelCredentialMutation.graphql";
import type { GitAccessPanelRevokeMutation } from "@/__generated__/GitAccessPanelRevokeMutation.graphql";
import { useConfirmation } from "@/src/useConfirmation";
import { ContentCopy } from "@mui/icons-material";
import { Alert, Button } from "@mui/material";
import { useId, useState } from "react";
import { graphql, useMutation, useRelayEnvironment } from "react-relay";
import { errorText, executeOnce } from "@/src/request";
import { formatDate } from "./format";
import { useCopy } from "./useCopy";

const credentialMutation = graphql`
  mutation GitAccessPanelCredentialMutation($repositoryId: UUID!) {
    gitCredential(repositoryId: $repositoryId) {
      username
      token
      command
      expiresAt
    }
  }
`;

type Credential = GitAccessPanelCredentialMutation["response"]["gitCredential"];

/** How to clone a repository: address, command and an access token. */
export function GitAccessPanel({
  assessmentId,
  repositoryId,
  cloneUrl,
  ideAvailable,
}: {
  assessmentId: string;
  repositoryId: string;
  cloneUrl: string;
  ideAvailable: boolean;
}) {
  const environment = useRelayEnvironment();
  const confirm = useConfirmation();
  // Lives here only, so it is gone when the panel closes.
  const [credential, setCredential] = useState<Credential | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [isRevoked, setIsRevoked] = useState(false);
  const [error, setError] = useState<unknown>(null);

  const [revoke, isRevoking] = useMutation<GitAccessPanelRevokeMutation>(
    graphql`
      mutation GitAccessPanelRevokeMutation($assessmentId: UUID!) {
        revokeGitCredentials(assessmentId: $assessmentId)
      }
    `,
  );

  async function createToken() {
    setError(null);
    setIsRevoked(false);
    setIsLoading(true);
    try {
      const { gitCredential } =
        await executeOnce<GitAccessPanelCredentialMutation>(
          environment,
          credentialMutation,
          { repositoryId },
        );
      setCredential(gitCredential);
    } catch (error) {
      setError(error);
    } finally {
      setIsLoading(false);
    }
  }

  async function revokeTokens() {
    const isSure = await confirm({
      title: "Revoke access tokens",
      message:
        "All your tokens for this exercise stop working, also those in cloned repositories" +
        (ideAvailable
          ? " and in EduIDE. End a running EduIDE session before you open the exercise there again."
          : "."),
      confirmText: "Revoke",
    });
    if (!isSure) return;
    setError(null);
    revoke({
      variables: { assessmentId },
      onCompleted: () => {
        setCredential(null);
        setIsRevoked(true);
      },
      onError: setError,
    });
  }

  return (
    <div className="flex min-w-0 flex-col gap-3 rounded-box border border-line-strong p-4">
      {credential ? (
        <>
          <CopyField
            key="command" // a new field, so that it gets the focus
            autoFocus
            label="1. Run this command"
            value={credential.command}
          />
          <CopyField
            label={`2. Git asks for the password of “${credential.username}”: paste this token`}
            value={credential.token}
          />
          <p className="text-sm text-fg-muted">
            Treat the token like a password. It opens this exercise only, is
            valid until {formatDate(credential.expiresAt)}, and disappears from
            this page when you close it.
          </p>
        </>
      ) : (
        <>
          <CopyField label="Address of the repository" value={cloneUrl} />
          <p className="text-sm text-fg-muted">
            Git needs an access token as the password. Your account password
            does not work here.
          </p>
        </>
      )}
      {isRevoked && (
        <Alert severity="success">Your access tokens were revoked.</Alert>
      )}
      {error != null && <Alert severity="error">{errorText(error)}</Alert>}
      <div className="flex flex-wrap gap-2">
        {!credential && (
          <Button variant="outlined" loading={isLoading} onClick={createToken}>
            Show command and token
          </Button>
        )}
        <Button
          variant={credential ? "outlined" : "text"}
          color="inherit"
          loading={isRevoking}
          onClick={revokeTokens}
        >
          Revoke my tokens
        </Button>
      </div>
    </div>
  );
}

function CopyField({
  label,
  value,
  autoFocus = false,
}: {
  label: string;
  value: string;
  autoFocus?: boolean;
}) {
  const id = useId();
  const { copied, copy } = useCopy();
  return (
    <div className="flex flex-wrap items-end gap-2">
      <div className="min-w-0 grow basis-60">
        <label htmlFor={id} className="mb-1 block text-sm text-fg-muted">
          {label}
        </label>
        <input
          id={id}
          type="text"
          readOnly
          autoFocus={autoFocus}
          autoComplete="off"
          spellCheck={false}
          value={value}
          onFocus={(event) => event.target.select()}
          className="h-tap w-full rounded-control border border-line-control bg-surface px-3 font-mono text-sm max-wide:text-base"
        />
      </div>
      <Button
        variant="outlined"
        color="inherit"
        startIcon={<ContentCopy />}
        aria-label={`Copy: ${label}`}
        sx={{ minWidth: 118 }}
        onClick={() => copy("value", value)}
      >
        {copied ? "Copied" : "Copy"}
      </Button>
    </div>
  );
}
