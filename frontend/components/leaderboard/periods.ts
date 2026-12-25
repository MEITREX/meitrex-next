import type { LeaderboardPeriod } from "@/components/gamification-guard/useFeatures";
import dayjs, { type Dayjs } from "dayjs";

export const periods: LeaderboardPeriod[] = ["WEEKLY", "MONTHLY", "ALL_TIME"];

export const periodLabels: Record<LeaderboardPeriod, string> = {
  WEEKLY: "Week",
  MONTHLY: "Month",
  ALL_TIME: "All time",
};

/** The date the server gives to all-time leaderboards. */
const EPOCH = dayjs("1970-01-01");

/** First day of the current period, or of the one `back` periods earlier. */
export function periodStart(period: LeaderboardPeriod, back = 0): Dayjs {
  const today = dayjs().startOf("day");
  switch (period) {
    case "WEEKLY":
      // weeks start on Monday
      return today.subtract(((today.day() + 6) % 7) + 7 * back, "day");
    case "MONTHLY":
      return today.startOf("month").subtract(back, "month");
    case "ALL_TIME":
      return EPOCH;
  }
}

export function toDateString(date: Dayjs) {
  return date.format("YYYY-MM-DD");
}

/** "3 – 9 Nov 2026", "November 2026" or "Since the start of the course". */
export function periodRange(period: LeaderboardPeriod, start: Dayjs): string {
  switch (period) {
    case "WEEKLY": {
      const end = start.add(6, "day");
      const isSameMonth = start.isSame(end, "month");
      return `${start.format(isSameMonth ? "D" : "D MMM")} – ${end.format("D MMM YYYY")}`;
    }
    case "MONTHLY":
      return start.format("MMMM YYYY");
    case "ALL_TIME":
      return "Since the start of the course";
  }
}
