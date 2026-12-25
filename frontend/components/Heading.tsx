import type { ReactNode } from "react";
import { PageHeader } from "./ui/PageHeader";

/** Older name of PageHeader with its props; use PageHeader in new code. */
export function Heading({
  title,
  overline,
  backButton = false,
  action,
}: {
  title: string;
  overline?: string;
  backButton?: boolean;
  action?: ReactNode;
}) {
  return (
    <PageHeader
      title={title}
      subtitle={overline}
      back={backButton}
      actions={action}
    />
  );
}
