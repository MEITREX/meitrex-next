import type { SearchResultsBox$key } from "@/__generated__/SearchResultsBox.graphql";
import { graphql, useFragment } from "react-relay";
import {
  AssessmentSearchResultGroup,
  MediaRecordSearchResultGroup,
} from "./SearchResultGroup";

const PLACES_PER_FILE = 3;

/** Search results, with all places in one file together, best first. */
export default function SearchResultsBox({
  searchResults: _searchResults,
}: {
  searchResults: SearchResultsBox$key;
}) {
  const searchResults = useFragment(
    graphql`
      fragment SearchResultsBox on SemanticSearchResult @relay(plural: true) {
        __typename
        score
        ... on MediaRecordSegmentSemanticSearchResult {
          mediaRecordSegment {
            mediaRecordId
          }
          ...SearchResultGroupMediaFragment @alias(as: "media")
        }
        ... on AssessmentSemanticSearchResult {
          assessmentId
          ...SearchResultGroupAssessmentFragment @alias(as: "assessment")
        }
      }
    `,
    _searchResults,
  );

  type Result = (typeof searchResults)[number];
  const groups = new Map<string, Result[]>();
  // The score is a distance: the smaller, the better.
  for (const result of searchResults.toSorted((a, b) => a.score - b.score)) {
    const id =
      result.mediaRecordSegment?.mediaRecordId ?? result.assessmentId ?? "";
    groups.set(id, [...(groups.get(id) ?? []), result]);
  }

  return (
    <ul className="flex flex-col gap-3">
      {[...groups].map(([id, results]) => {
        const [{ assessment }] = results;
        if (assessment) {
          return (
            <AssessmentSearchResultGroup key={id} _searchResults={assessment} />
          );
        }
        const places = results
          .map(({ media }) => media)
          .filter((media) => media != null);
        return (
          places.length > 0 && (
            <MediaRecordSearchResultGroup
              key={id}
              _searchResults={places}
              collapsedResultCount={PLACES_PER_FILE}
            />
          )
        );
      })}
    </ul>
  );
}
