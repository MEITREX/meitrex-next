import type { BloomLevel as SchemaBloomLevel } from "@/__generated__/useSaveQuestionAddAssociationMutation.graphql";

/**
 * Kind of thinking a task asks for. Relay generates the type again for every
 * query; import it from here, so that no component depends on another's query.
 */
export type BloomLevel = SchemaBloomLevel;
