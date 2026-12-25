import { PageHeader } from "@/components/ui/PageHeader";
import type { ReactNode } from "react";

/** A legal page. These texts are German, unlike the rest of the platform. */
export function LegalText({
  title,
  children,
}: {
  title: string;
  children: ReactNode;
}) {
  return (
    <main lang="de">
      <PageHeader title={title} />
      <div className="flex max-w-prose flex-col gap-4 wrap-anywhere [&_a]:text-primary [&_a]:underline [&_h2]:mt-3 [&_h2]:text-[19px]/6 [&_h2]:font-medium [&_ul]:list-disc [&_ul]:pl-6">
        {children}
      </div>
    </main>
  );
}
