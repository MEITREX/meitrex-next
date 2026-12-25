import { usePublicSettings } from "@/src/publicSettings";

export type UploadRules = {
  /** File name endings in lower case, without dot. Empty allows all. */
  types: string[];
  maxMegabytes: number | undefined;
};

/** What the server accepts, to tell people before they upload. */
export function useUploadRules(
  courseId: string,
  /** "material": what lecturers provide. "submission": what students hand in. */
  kind: "material" | "submission",
): UploadRules {
  const { number, list } = usePublicSettings(courseId);
  const maximum = number(`media.${kind}.max-size-mb`) ?? 0;
  return {
    types: list(`media.${kind}.file-types`),
    maxMegabytes: maximum > 0 ? maximum : undefined,
  };
}

const sizeText = (megabytes: number) =>
  megabytes >= 1024
    ? `${Math.round(megabytes / 102.4) / 10} GB`
    : `${megabytes} MB`;

export function describeRules({ types, maxMegabytes }: UploadRules) {
  const names = types.map((type) => type.toUpperCase()).join(", ");
  if (!maxMegabytes) return names;
  const size = `${sizeText(maxMegabytes)} per file`;
  return names ? `${names}, up to ${size}` : `Up to ${size}`;
}

/** The reason why the server would refuse the file, if any. */
export function problemWith(file: File, { types, maxMegabytes }: UploadRules) {
  const ending = file.name.includes(".")
    ? file.name.split(".").pop()!.toLowerCase()
    : "";
  if (types.length > 0 && !types.includes(ending)) {
    return `This file type is not allowed. Allowed: ${types.join(", ")}.`;
  }
  if (maxMegabytes && file.size > maxMegabytes * 1024 * 1024) {
    return `The file is larger than ${sizeText(maxMegabytes)}.`;
  }
  if (file.size === 0) return "The file is empty.";
  return undefined;
}
