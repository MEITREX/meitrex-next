import type { SearchFormQuery } from "@/__generated__/SearchFormQuery.graphql";
import { Search, Tune } from "@mui/icons-material";
import { Autocomplete, Button, Skeleton, TextField } from "@mui/material";
import { useRouter } from "@/src/navigation";
import { type FormEvent, Suspense, useId, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import {
  DEFAULT_COUNT,
  MAX_COUNT,
  type SearchInput,
  toSearchUrl,
} from "./searchParams";

export function SearchForm({ search }: { search: SearchInput }) {
  const router = useRouter();
  const filtersId = useId();
  const [query, setQuery] = useState(search.query);
  const [count, setCount] = useState(String(search.count));
  const [courseIds, setCourseIds] = useState(search.courseIds);
  const [showFilters, setShowFilters] = useState(
    search.courseIds.length > 0 || search.count !== DEFAULT_COUNT,
  );

  const submit = (event: FormEvent) => {
    event.preventDefault();
    if (!query.trim()) return;
    router.push(
      toSearchUrl(
        showFilters
          ? { query, courseIds, count: Number(count) || DEFAULT_COUNT }
          : { query, courseIds: [], count: DEFAULT_COUNT },
      ),
    );
  };

  return (
    <form role="search" onSubmit={submit} className="flex flex-col gap-3">
      <div className="flex gap-2">
        <TextField
          fullWidth
          size="small"
          placeholder="What are you looking for?"
          value={query}
          onChange={(event) => setQuery(event.target.value)}
          slotProps={{
            htmlInput: {
              type: "search",
              enterKeyHint: "search",
              "aria-label": "Search in your courses",
            },
            input: { sx: { minHeight: "var(--mx-tap)" } },
          }}
        />
        <Button
          type="submit"
          variant="contained"
          aria-label="Search"
          sx={{ flex: "none" }}
        >
          <Search />
        </Button>
      </div>
      <Button
        color="inherit"
        startIcon={<Tune />}
        aria-expanded={showFilters}
        aria-controls={filtersId}
        onClick={() => setShowFilters(!showFilters)}
        sx={{ alignSelf: "start" }}
      >
        {showFilters ? "Search without filters" : "Filters"}
      </Button>
      <div id={filtersId} hidden={!showFilters}>
        {showFilters && (
          <div className="flex flex-col gap-4 rounded-card bg-surface-muted p-4">
            <Suspense fallback={<Skeleton variant="rounded" height={40} />}>
              <CourseFilter selected={courseIds} onChange={setCourseIds} />
            </Suspense>
            <TextField
              size="small"
              type="number"
              label="Number of results"
              value={count}
              onChange={(event) => setCount(event.target.value)}
              sx={{ maxWidth: 200 }}
              slotProps={{
                htmlInput: { min: 1, max: MAX_COUNT, inputMode: "numeric" },
              }}
            />
          </div>
        )}
      </div>
    </form>
  );
}

function CourseFilter({
  selected,
  onChange,
}: {
  selected: string[];
  onChange: (courseIds: string[]) => void;
}) {
  const { currentUserInfo } = useLazyLoadQuery<SearchFormQuery>(
    graphql`
      query SearchFormQuery {
        currentUserInfo {
          id
          availableCourseMemberships {
            role
            course {
              id
              title
            }
          }
        }
      }
    `,
    {},
  );
  const courses = currentUserInfo.availableCourseMemberships.map(
    ({ course }) => course,
  );

  return (
    <Autocomplete
      multiple
      size="small"
      options={courses}
      value={courses.filter(({ id }) => selected.includes(id))}
      getOptionLabel={({ title }) => title}
      getOptionKey={({ id }) => id}
      onChange={(_, value) => onChange(value.map(({ id }) => id))}
      renderInput={(params) => (
        <TextField {...params} label="Only in these courses" />
      )}
    />
  );
}
