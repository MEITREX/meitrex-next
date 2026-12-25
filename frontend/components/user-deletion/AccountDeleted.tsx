import { EmptyState } from "@/components/ui/EmptyState";
import { CONTACT_ADDRESS } from "@/src/contact";
import type { Farewell } from "@/src/farewell";
import { PersonOffOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import type { ReactNode } from "react";

const TEXTS: Record<Farewell, { title: string; text: ReactNode }> = {
  accountDeleted: {
    title: "Your account has been deleted",
    text: "Your data is being removed now, which can take a few minutes. You have been signed out.",
  },
  dataDeleted: {
    title: "Your data has been deleted",
    text: "It is being removed now, which can take a few minutes. You have been signed out. The account itself is managed outside of MEITREX and still exists. You can sign in with it again after about a day and then start from scratch.",
  },
  deletedByOthers: {
    title: "This account has been deleted",
    text: (
      <>
        You have been signed out, and the data of the account is being removed.
        If you did not expect this, write to{" "}
        <a
          href={`mailto:${CONTACT_ADDRESS}`}
          className="text-primary underline"
        >
          {CONTACT_ADDRESS}
        </a>
        .
      </>
    ),
  },
  signedOutElsewhere: {
    title: "You have signed out",
    text: "You have signed out in another tab, so this one is closed as well.",
  },
};

/** Shown in place of the app after the user has been signed out. */
export function AccountDeleted({
  farewell,
  onSignIn,
}: {
  farewell: Farewell;
  onSignIn: () => void;
}) {
  const { title, text } = TEXTS[farewell] ?? TEXTS.deletedByOthers;
  return (
    <main className="mx-auto max-w-2xl p-4 wide:pt-20">
      <EmptyState
        title={title}
        icon={<PersonOffOutlined />}
        action={
          <Button variant="outlined" onClick={onSignIn}>
            Go to the sign-in page
          </Button>
        }
      >
        <span className="wrap-anywhere">{text}</span>
      </EmptyState>
    </main>
  );
}
