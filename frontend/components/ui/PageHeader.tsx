import { usePhoneHeaderSlot } from "@/components/shell/PhoneHeader";
import { useIsWide } from "@/src/useIsWide";
import { ChevronLeft } from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { Link, useRouter } from "@/src/navigation";
import { type ReactNode, Suspense } from "react";

/**
 * Title of a page. On phones title, subtitle and back button move into the bar
 * above the sheet, and only the actions stay on the page.
 */
export function PageHeader({
  title,
  subtitle,
  back,
  actions,
  inLayout = false,
}: {
  title: string;
  subtitle?: ReactNode;
  /** Where "back" leads: a link with its name, or true for the last page. */
  back?: boolean | { href: string; label: string };
  actions?: ReactNode;
  /** For layouts: on phones the header of a page inside replaces this one. */
  inLayout?: boolean;
}) {
  const router = useRouter();
  const isWide = useIsWide();
  const { isActive, renderInHeader } = usePhoneHeaderSlot({
    enabled: !isWide,
    layout: inLayout,
  });

  const backButton =
    typeof back === "object" ? (
      <IconButton
        component={Link}
        href={back.href}
        aria-label={`Back to ${back.label}`}
      >
        <ChevronLeft />
      </IconButton>
    ) : back ? (
      <IconButton aria-label="Back" onClick={() => router.back()}>
        <ChevronLeft />
      </IconButton>
    ) : null;

  if (!isWide) {
    return (
      <>
        {renderInHeader(
          <>
            {backButton}
            <div className={`min-w-0 grow ${backButton ? "" : "pl-3"}`}>
              <h1 className="line-clamp-2 text-[19px]/6 font-medium wrap-anywhere">
                {title}
              </h1>
              {subtitle && (
                <div className="truncate text-[13px]/[18px] text-fg-muted">
                  {subtitle}
                </div>
              )}
            </div>
          </>,
        )}
        {isActive && actions && (
          <div className="mb-4 flex flex-wrap gap-2">
            {/* If they hid the page while loading, this header would give up
                the bar, unmount them and start again without end. */}
            <Suspense fallback={null}>{actions}</Suspense>
          </div>
        )}
      </>
    );
  }

  return (
    <div className="mb-6">
      {typeof back === "object" && (
        <Link
          href={back.href}
          className="mb-3 -ml-1 flex min-h-8 w-fit items-center gap-1 rounded-control pr-2 text-sm text-primary hover:text-nav-active hover:underline"
        >
          <ChevronLeft fontSize="small" />
          {back.label}
        </Link>
      )}
      <div className="flex flex-wrap items-start justify-between gap-x-6 gap-y-3">
        <div className="flex min-w-0 flex-1 basis-80 items-start gap-1">
          {back === true && <div className="-ml-2">{backButton}</div>}
          <div className="min-w-0">
            <h1 className="text-[32px]/10 wrap-anywhere">{title}</h1>
            {subtitle && <div className="text-fg-muted">{subtitle}</div>}
          </div>
        </div>
        {actions && (
          <div className="flex flex-wrap items-center gap-2">{actions}</div>
        )}
      </div>
    </div>
  );
}
