import { WarningAmberOutlined } from "@mui/icons-material";
import { Alert, AlertTitle } from "@mui/material";

/** For staff only, wherever they look at results or decide about points. */
export function TamperNote() {
  return (
    <p className="max-w-prose text-sm text-fg-muted">
      Automatic points are not tamper-proof, because the code of students runs
      together with the tests: look at the code before a grade counts.
    </p>
  );
}

/** Why a result may be manipulated, in a result. */
export function SuspicionAlert({
  reasons,
  isStaffCode,
}: {
  reasons: readonly string[];
  /** Template or solution. */
  isStaffCode: boolean;
}) {
  if (reasons.length === 0) return null;
  return (
    <Alert severity="warning" role="note">
      <AlertTitle>
        {isStaffCode ? "Unusual test results" : "Result may be manipulated"}
      </AlertTitle>
      <ul className="list-disc pl-5 wrap-anywhere">
        {reasons.map((reason) => (
          <li key={reason}>{reason}</li>
        ))}
      </ul>
      <p className="mt-1">
        {isStaffCode
          ? "What the build of the solution does as well is not held against students."
          : "This is a hint, not a proof."}
      </p>
    </Alert>
  );
}

/** The same in a list. Only spans, because it can be part of a button. */
export function SuspicionMark({
  reasons,
  showsReasons = true,
}: {
  reasons: readonly string[];
  showsReasons?: boolean;
}) {
  if (reasons.length === 0) return null;
  return (
    <span className="flex min-w-0 items-start gap-1.5 text-sm">
      <WarningAmberOutlined fontSize="small" className="text-warning" />
      <span className="min-w-0 wrap-anywhere">
        <span className="font-medium text-warning">
          Result may be manipulated{showsReasons && ". "}
        </span>
        {showsReasons &&
          reasons.map((reason) => (
            <span key={reason} className="block">
              {reason}
            </span>
          ))}
      </span>
    </span>
  );
}
