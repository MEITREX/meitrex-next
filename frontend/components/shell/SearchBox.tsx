import {
  SearchBoxQuery,
  SearchBoxQuery$data,
} from "@/__generated__/SearchBoxQuery.graphql";
import { Search } from "@mui/icons-material";
import {
  Autocomplete,
  CircularProgress,
  InputAdornment,
  TextField,
} from "@mui/material";
import dayjs from "dayjs";
import duration from "dayjs/plugin/duration";
import { debounce, orderBy } from "lodash-es";
import { useRouter } from "@/src/navigation";
import { useMemo, useState, useTransition } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

dayjs.extend(duration);

const MIN_TERM_LENGTH = 3;
const MAX_RESULTS = 15;

type SearchResult = {
  title: string;
  url: string;
  details?: string;
};

/** Search with suggestions; opens the search page for all results. */
export function SearchBox() {
  const router = useRouter();
  const [input, setInput] = useState("");
  const [term, setTerm] = useState("");
  const [isPending, startTransition] = useTransition();

  const { semanticSearch } = useLazyLoadQuery<SearchBoxQuery>(
    graphql`
      query SearchBoxQuery($term: String!, $skip: Boolean!) {
        semanticSearch(queryText: $term, count: 30) @skip(if: $skip) {
          score
          ... on AssessmentSemanticSearchResult {
            assessmentId
            score
            assessment {
              id
              __typename
              ... on FlashcardSetAssessment {
                metadata {
                  name
                  courseId
                  course {
                    id
                    title
                  }
                }
              }
              ... on QuizAssessment {
                metadata {
                  name
                  courseId
                  course {
                    id
                    title
                  }
                }
              }
            }
          }
          ... on MediaRecordSegmentSemanticSearchResult {
            mediaRecordSegment {
              id
              __typename
              ... on VideoRecordSegment {
                startTime
                mediaRecord {
                  id
                  name
                  contents {
                    id
                    metadata {
                      name
                      course {
                        id
                        title
                      }
                    }
                  }
                }
              }
              ... on DocumentRecordSegment {
                page
                mediaRecord {
                  id
                  name
                  contents {
                    id
                    metadata {
                      name
                      course {
                        id
                        title
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }
    `,
    { term, skip: term.length < MIN_TERM_LENGTH },
  );

  const search = useMemo(
    () => debounce((value) => startTransition(() => setTerm(value)), 150),
    [],
  );

  const options = toOptions(semanticSearch, term);

  return (
    <Autocomplete<SearchResult, false, false, true>
      freeSolo
      size="small"
      value={null}
      inputValue={input}
      options={options}
      filterOptions={(all) => all}
      getOptionLabel={(option) =>
        typeof option === "string" ? option : option.title
      }
      getOptionKey={(option) =>
        typeof option === "string" ? option : option.url
      }
      onInputChange={(_, value) => {
        setInput(value);
        search(value.trim());
      }}
      onChange={(_, value) => {
        if (!value) return;
        router.push(typeof value === "string" ? searchUrl(value) : value.url);
        setInput("");
        search("");
      }}
      renderOption={({ key, ...props }, option) => (
        <li key={key} {...props}>
          <div className="min-w-0 py-1 wrap-anywhere">
            {option.title}
            {option.details && (
              <div className="text-[13px] text-fg-muted">{option.details}</div>
            )}
          </div>
        </li>
      )}
      slotProps={{
        popper: { placement: "bottom-start", sx: { minWidth: 320 } },
      }}
      renderInput={(params) => (
        <TextField
          {...params}
          placeholder="Search"
          slotProps={{
            ...params.slotProps,
            htmlInput: {
              ...params.slotProps.htmlInput,
              "aria-label": "Search",
            },
            input: {
              ...params.slotProps.input,
              sx: { minHeight: "var(--mx-tap)" },
              startAdornment: (
                <InputAdornment position="start" sx={{ ml: 0.5 }}>
                  {isPending ? <CircularProgress size={22} /> : <Search />}
                </InputAdornment>
              ),
            },
          }}
        />
      )}
    />
  );
}

function searchUrl(term: string) {
  return `/search?query=${encodeURIComponent(term)}`;
}

function toOptions(
  results: SearchBoxQuery$data["semanticSearch"],
  term: string,
): SearchResult[] {
  if (term.length < MIN_TERM_LENGTH) return [];
  const found = orderBy(results ?? [], "score")
    .slice(0, MAX_RESULTS)
    .flatMap(toResults);
  return [
    ...found,
    {
      title: "Show all results",
      details: `for "${term}"`,
      url: searchUrl(term),
    },
  ];
}

function toResults(
  result: NonNullable<SearchBoxQuery$data["semanticSearch"]>[number],
): SearchResult[] {
  const { assessment, mediaRecordSegment: segment } = result;

  if (assessment?.metadata) {
    const { name, courseId, course } = assessment.metadata;
    const type =
      assessment.__typename === "QuizAssessment" ? "quiz" : "flashcards";
    return [
      {
        title: name,
        details: course.title,
        url: `/courses/${courseId}/${type}/${result.assessmentId}`,
      },
    ];
  }

  if (!segment?.mediaRecord) return [];
  const { mediaRecord } = segment;
  const isDocument = segment.__typename === "DocumentRecordSegment";
  const position = isDocument
    ? `page ${(segment.page ?? 0) + 1}`
    : dayjs.duration(segment.startTime ?? 0, "seconds").format("HH:mm:ss");
  const target = isDocument
    ? `selectedDocument=${mediaRecord.id}&page=${(segment.page ?? 0) + 1}`
    : `selectedVideo=${mediaRecord.id}&videoPosition=${segment.startTime}`;

  return mediaRecord.contents.flatMap((content) =>
    content
      ? [
          {
            title: mediaRecord.name,
            details: `${content.metadata.course.title}, ${content.metadata.name}, ${position}`,
            url: `/courses/${content.metadata.course.id}/media/${content.id}?${target}`,
          },
        ]
      : [],
  );
}
