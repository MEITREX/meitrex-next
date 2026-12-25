import type { PublicSettings } from "@/src/publicSettings";

/** What happens to the data of somebody who leaves a course or is removed. */
export function dataAfterLeaving(settings: PublicSettings, isSelf: boolean) {
  const days = settings.number("course.former-members.keep-days");
  const when =
    days === undefined
      ? "some time later"
      : days === 0
        ? "in the following night"
        : days === 1
          ? "one day later"
          : `${days} days later`;

  return isSelf
    ? `What you did in it (progress, answers, submissions and grades) is deleted ${when}. If you join again before that, you find everything as it was.`
    : `What this person did in it (progress, answers, submissions and grades) is deleted ${when}, so export grades you still need before that. Whoever joins again earlier finds everything as it was.`;
}
