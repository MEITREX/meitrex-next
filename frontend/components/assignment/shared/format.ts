/** For example "19 Jan 2027, 23:59". */
export function formatDateTime(iso: string) {
  return new Date(iso).toLocaleString("en-GB", {
    day: "numeric",
    month: "short",
    year: "numeric",
    hour: "2-digit",
    minute: "2-digit",
  });
}

export function formatDate(iso: string) {
  return new Date(iso).toLocaleDateString("en-GB", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}

export function plural(count: number, one: string, many = `${one}s`) {
  return `${count} ${count === 1 ? one : many}`;
}

export function personName(person: {
  firstName?: string | null;
  lastName?: string | null;
  userName?: string | null;
}) {
  return (
    [person.lastName, person.firstName].filter(Boolean).join(", ") ||
    person.userName ||
    "Unknown user"
  );
}

/** With at most one decimal place. */
export function formatNumber(value: number) {
  return value.toLocaleString("en-GB", { maximumFractionDigits: 1 });
}
