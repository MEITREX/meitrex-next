import type { OpenIdeButtonMutation } from "@/__generated__/OpenIdeButtonMutation.graphql";
import { OpenInNew } from "@mui/icons-material";
import { Button } from "@mui/material";
import { useState } from "react";
import { graphql, useRelayEnvironment } from "react-relay";
import { errorText, executeOnce } from "@/src/request";

const mutation = graphql`
  mutation OpenIdeButtonMutation($repositoryId: UUID!) {
    startIdeSession(repositoryId: $repositoryId) {
      url
    }
  }
`;

/**
 * Opens a repository in EduIDE. The address contains a git token, so it goes
 * straight into the new window and is kept nowhere.
 */
export function OpenIdeButton({
  repositoryId,
  isMain = false,
  onError,
}: {
  repositoryId: string;
  isMain?: boolean;
  onError: (message: string | null) => void;
}) {
  const environment = useRelayEnvironment();
  const [isLoading, setIsLoading] = useState(false);

  async function open() {
    onError(null);
    // Browsers allow new windows only right after the click, before the answer.
    const ideWindow = window.open("", "_blank");
    if (!ideWindow) {
      onError(
        "Your browser blocked the new window. Allow pop-ups for this page and try again.",
      );
      return;
    }
    ideWindow.opener = null;
    ideWindow.document.title = "EduIDE";
    ideWindow.document.body.textContent = "Opening EduIDE…";

    setIsLoading(true);
    try {
      const { startIdeSession } = await executeOnce<OpenIdeButtonMutation>(
        environment,
        mutation,
        { repositoryId },
      );
      if (!/^https?:\/\//.test(startIdeSession.url)) throw new Error();
      ideWindow.location.replace(startIdeSession.url);
    } catch (error) {
      ideWindow.close();
      onError(`EduIDE could not be opened. ${errorText(error)}`);
    } finally {
      setIsLoading(false);
    }
  }

  return (
    <Button
      variant={isMain ? "contained" : "outlined"}
      color={isMain ? "primary" : "inherit"}
      startIcon={<OpenInNew />}
      loading={isLoading}
      onClick={open}
    >
      Open in EduIDE
    </Button>
  );
}
