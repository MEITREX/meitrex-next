import type { pageSemanticSearchQuery } from "@/__generated__/pageSemanticSearchQuery.graphql";
import SearchResultsBox from "@/components/search/SearchResultsBox";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { Search, SearchOff } from "@mui/icons-material";
import { useSearchParams } from "@/src/navigation";
import { Suspense } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import { SearchForm } from "./SearchForm";
import { readSearch, type SearchInput } from "./searchParams";

export default function SearchPage() {
  const searchParams = useSearchParams();
  const search = readSearch(searchParams);

  return (
    <main>
      <PageHeader title="Search" />
      <div className="flex max-w-4xl flex-col gap-6">
        {/* The key takes over a search started in the sidebar. */}
        <SearchForm key={searchParams.toString()} search={search} />
        {search.query ? (
          <Suspense fallback={<LoadingState label="Searching" />}>
            <Results search={search} />
          </Suspense>
        ) : (
          <EmptyState title="Search your courses" icon={<Search />}>
            Finds slides, videos, quizzes and flashcards, also by meaning.
          </EmptyState>
        )}
      </div>
    </main>
  );
}

function Results({
  search: { query, count, courseIds },
}: {
  search: SearchInput;
}) {
  const { semanticSearch } = useLazyLoadQuery<pageSemanticSearchQuery>(
    graphql`
      query pageSemanticSearchQuery(
        $query: String!
        $count: Int!
        $courseWhitelist: [UUID!]
      ) {
        semanticSearch(
          queryText: $query
          count: $count
          courseWhitelist: $courseWhitelist
        ) {
          __typename
          ...SearchResultsBox
        }
      }
    `,
    {
      query,
      count,
      courseWhitelist: courseIds.length > 0 ? courseIds : null,
    },
  );

  if (semanticSearch.length === 0) {
    return (
      <EmptyState title="Nothing found" icon={<SearchOff />}>
        Try other words
        {courseIds.length > 0 && ", or search in all courses"}.
      </EmptyState>
    );
  }
  return (
    <section aria-label="Results">
      <SearchResultsBox searchResults={semanticSearch} />
    </section>
  );
}
