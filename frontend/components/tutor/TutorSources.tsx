import {
  CheckCircleOutlined,
  DescriptionOutlined,
  ErrorOutlined,
  HelpOutlined,
  HistoryOutlined,
  PlayArrowOutlined,
} from "@mui/icons-material";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";
import {
  type CitedSource,
  placeOf,
  sourceHref,
  type SourceState,
  stateOf,
} from "./sources";
import type { Source } from "./tutorApi";

/** The sources of an answer: where they are, what they say, and the check. */
export function TutorSources({
  sources,
  courseId,
  isChecking,
  onNavigate,
}: {
  sources: readonly CitedSource[];
  /** The course of the chat, if it has one. */
  courseId: string | null;
  /** The check of the sources is still running. */
  isChecking: boolean;
  onNavigate?: () => void;
}) {
  if (sources.length === 0) return null;

  return (
    <section>
      <h4 className="mb-1.5 text-[13px] font-medium text-fg-muted">Sources</h4>
      <ol className="flex flex-col gap-2">
        {sources.map(({ number, label, source, uses }) => (
          <li
            key={number}
            className="min-w-0 rounded-control border border-line-strong"
          >
            {source ? (
              <SourceLink
                label={label}
                source={source}
                courseId={courseId}
                onNavigate={onNavigate}
              />
            ) : (
              <p className="flex min-h-12 items-center gap-2.5 px-2.5 py-1.5 text-sm text-fg-muted">
                <span className="font-bold">[{label}]</span>
                You can no longer open this source.
              </p>
            )}
            <div className="flex flex-col gap-1 px-2.5 pb-2 text-[13px]/[18px] text-fg-muted">
              <Check
                state={stateOf(uses)}
                claims={uses
                  .filter(
                    ({ verdict }) =>
                      verdict === "PARTIAL" || verdict === "UNSUPPORTED",
                  )
                  .map(({ claim }) => claim)}
                isChecking={isChecking}
              />
              {source?.documentChanged && (
                <State icon={<HistoryOutlined sx={{ fontSize: 16 }} />}>
                  The file has changed since this answer.
                </State>
              )}
              <Quotes
                quotes={[
                  ...new Set(uses.flatMap((use) => use.source?.quote || [])),
                ]}
              />
            </div>
          </li>
        ))}
      </ol>
    </section>
  );
}

function SourceLink({
  label,
  source,
  courseId,
  onNavigate,
}: {
  label: number;
  source: Source;
  courseId: string | null;
  onNavigate?: () => void;
}) {
  const Icon =
    source.startSeconds != null ? PlayArrowOutlined : DescriptionOutlined;
  const content = (
    <>
      <span className="font-bold text-primary">[{label}]</span>
      <Icon fontSize="small" className="flex-none text-media" />
      <span className="min-w-0 grow text-sm/[19px] wrap-anywhere">
        {source.mediaRecordName},{" "}
        <span className="whitespace-nowrap text-fg-muted">
          {placeOf(source)}
        </span>
      </span>
    </>
  );
  const classes = "flex min-h-12 items-center gap-2.5 px-2.5 py-1.5";
  const href = sourceHref(source, courseId);
  return href ? (
    <Link
      href={href}
      onClick={onNavigate}
      className={`${classes} rounded-control hover:bg-surface-hover`}
    >
      {content}
    </Link>
  ) : (
    <div className={classes}>{content}</div>
  );
}

function Check({
  state,
  claims,
  isChecking,
}: {
  state: SourceState;
  /** The statements that the source supports in part or not at all. */
  claims: string[];
  isChecking: boolean;
}) {
  switch (state) {
    case "supported":
      return (
        <State icon={<CheckCircleOutlined color="success" sx={iconSize} />}>
          Checked: supports the answer
        </State>
      );
    case "partial":
    case "unsupported": {
      const isPartial = state === "partial";
      return claims.map((claim) => (
        <State
          key={claim}
          icon={
            isPartial ? (
              <HelpOutlined color="warning" sx={iconSize} />
            ) : (
              <ErrorOutlined color="error" sx={iconSize} />
            )
          }
        >
          {isPartial ? "Supports only in part" : "May not support"}: “{claim}”
        </State>
      ));
    }
    case "unchecked":
      return (
        <State icon={<HelpOutlined sx={iconSize} />}>
          {isChecking ? "Being checked…" : "Not checked"}
        </State>
      );
  }
}

const iconSize = { fontSize: 16, mt: "1px" };

function State({ icon, children }: { icon: ReactNode; children: ReactNode }) {
  return (
    <p className="flex items-start gap-1.5">
      {icon}
      <span className="min-w-0 wrap-anywhere">{children}</span>
    </p>
  );
}

function Quotes({ quotes }: { quotes: string[] }) {
  if (quotes.length === 0) return null;
  return (
    <details>
      <summary className="w-fit cursor-pointer py-0.5 max-wide:min-h-tap max-wide:py-3">
        {quotes.length === 1 ? "Quoted passage" : "Quoted passages"}
      </summary>
      {quotes.map((quote) => (
        <blockquote
          key={quote}
          className="mt-1 border-l-4 border-line-strong pl-2.5 wrap-anywhere"
        >
          {quote}
        </blockquote>
      ))}
    </details>
  );
}
