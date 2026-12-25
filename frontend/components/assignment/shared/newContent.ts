import type { ContentMetadataPayload } from "@/components/ContentMetadataFormSection";

/** What a new exercise starts with, so that only its name must be entered. */
export const newContentMetadata = (): ContentMetadataPayload => ({
  name: "",
  rewardPoints: 50,
  suggestedDate: new Date().toISOString(),
  tagNames: [],
});
