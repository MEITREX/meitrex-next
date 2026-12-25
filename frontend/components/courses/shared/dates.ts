import dayjs from "dayjs";

/** "18 Jan" on one line, with the year if it is not the current one. */
export function formatDay(date: string) {
  const day = dayjs(date);
  return day.format(
    day.isSame(dayjs(), "year") ? "D[\u00a0]MMM" : "D[\u00a0]MMM[\u00a0]YYYY",
  );
}

/** "18 Jan, 23:59" */
export function formatDayAndTime(date: string) {
  return `${formatDay(date)}, ${dayjs(date).format("HH:mm")}`;
}

/**
 * What students read about the date a lecturer suggests for a content. It is no
 * deadline, so nobody is late: "due" is only for dates that close something and
 * for repetitions.
 */
export function suggestedText(date: string) {
  return `${isPast(date) ? "Planned" : "Suggested"} for ${formatDay(date)}`;
}

export function isPast(date: string) {
  return dayjs(date).isBefore(dayjs());
}
