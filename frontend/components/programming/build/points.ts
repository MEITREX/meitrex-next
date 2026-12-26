import { formatNumber } from "../format";

type Result = {
  readonly buildFailed: boolean;
  readonly credits: number;
  readonly maxCredits: number;
};

/** The server leaves out tests that are hidden. Without a build none of them can pass, so then all points are lost. */
export const reachable = (result: Result, totalCredits: number) =>
  result.buildFailed ? totalCredits : result.maxCredits;

/** "3 of 5 points", or that there are none if all tests are hidden. */
export function pointsText(result: Result, totalCredits: number) {
  const max = formatNumber(reachable(result, totalCredits));
  return max === "0"
    ? "No points to show yet"
    : `${formatNumber(result.credits)} of ${max} points`;
}
