import type { MediaType } from "@/__generated__/ContentLinkFragment.graphql";
import { contentKind } from "@/components/content-link/contentKind";

export function MediaRecordIcon({ type }: { type: MediaType }) {
  const { icon: Icon } = contentKind("MediaContent", { mediaTypes: [type] });
  return <Icon className="flex-none text-media" />;
}
