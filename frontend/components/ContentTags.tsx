import { ContentTags$key } from "@/__generated__/ContentTags.graphql";
import { Chip } from "@mui/material";
import { graphql, useFragment } from "react-relay";

export function ContentTags({ metadata }: { metadata: ContentTags$key }) {
  const { tagNames } = useFragment(
    graphql`
      fragment ContentTags on ContentMetadata {
        tagNames
      }
    `,
    metadata,
  );
  if (tagNames.length === 0) return null;

  return (
    <ul aria-label="Tags" className="mt-4 mb-1 flex flex-wrap gap-2">
      {tagNames.map((tag) => (
        <li key={tag} className="min-w-0">
          <Chip size="small" variant="outlined" label={`#${tag}`} />
        </li>
      ))}
    </ul>
  );
}
