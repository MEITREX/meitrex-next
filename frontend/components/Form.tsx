import { Typography } from "@mui/material";
import { ReactElement, ReactNode } from "react";

export function FormDivider() {
  // Nothing to divide above the first section.
  return <hr className="col-span-full my-2 border-line first:hidden" />;
}

export function FormSection({
  title,
  subtitle,
  children,
}: {
  title: string;
  subtitle?: string;
  children?: ReactNode;
}) {
  return (
    <>
      <FormDivider />
      <div>
        <Typography className="sm:pl-4 sm:pt-2 font-medium!">
          {title}
        </Typography>
        <div className="sm:pl-4 sm:pt-1 sm:max-w-50 wrap-break-word text-[13px]/[18px] text-fg-muted">
          {subtitle}
        </div>
      </div>
      <div className="flex flex-col gap-3 items-start min-w-0 sm:pr-4">
        {children}
      </div>
    </>
  );
}

export function FormActions({
  children,
}: {
  children: ReactElement<any> | ReactElement<any>[];
}) {
  return (
    <>
      <FormDivider />
      <div className="max-sm:hidden"></div>
      <div className="flex flex-wrap gap-2 items-center">{children}</div>
    </>
  );
}

export function Form({ children }: { children: ReactNode }) {
  return (
    <div className="grid gap-3 sm:w-fit sm:grid-cols-[max-content_minmax(0,auto)] sm:gap-x-12 lg:gap-x-24">
      {children}
    </div>
  );
}
