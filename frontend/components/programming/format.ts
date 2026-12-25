import dayjs from "dayjs";
import relativeTime from "dayjs/plugin/relativeTime";

dayjs.extend(relativeTime);

const number = new Intl.NumberFormat("en", { maximumFractionDigits: 2 });

export const formatNumber = (value: number) => number.format(value);

export const formatDate = (iso: string) =>
  dayjs(iso).format("D MMM YYYY, HH:mm");

export const fromNow = (iso: string) => dayjs(iso).fromNow();

export const isPast = (iso: string) => !dayjs(iso).isAfter(dayjs());

export const plural = (count: number, one: string, many = `${one}s`) =>
  `${formatNumber(count)} ${count === 1 ? one : many}`;

export const shortSha = (sha: string) => sha.slice(0, 7);
