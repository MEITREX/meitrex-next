import type { ContentMediaDisplayFragment$key } from "@/__generated__/ContentMediaDisplayFragment.graphql";
import {
  type DocumentVersion,
  DocumentView,
  versionsOf,
} from "@/components/media/DocumentView";
import {
  ImageFile,
  MissingFile,
  UnviewableFile,
} from "@/components/media/FileFallback";
import { fileKind } from "@/components/media/fileKind";
import { Player } from "@/components/media/Player";
import { useState } from "react";
import { graphql, useFragment } from "react-relay";

/** One file on its own, for example inside a question. */
export function ContentMediaDisplay({
  _record,
  onProgressChange,
}: {
  _record: ContentMediaDisplayFragment$key;
  onProgressChange?: (fraction: number) => void;
}) {
  const file = useFragment(
    graphql`
      fragment ContentMediaDisplayFragment on MediaRecord {
        id
        type
        name
        contentType
        downloadUrl
        attachmentUrl
        standardizedDownloadUrl
      }
    `,
    _record,
  );
  const [chosen, setChosen] = useState<DocumentVersion>();
  const [page, setPage] = useState<number>();

  switch (fileKind(file)) {
    case "player":
      return <Player file={file} />;
    case "document":
      return (
        <DocumentView
          file={file}
          version={chosen ?? versionsOf(file)[0]}
          onVersionChange={(version) => {
            setChosen(version);
            setPage(undefined);
          }}
          page={page}
          onPageChange={setPage}
          onProgressChange={onProgressChange}
        />
      );
    case "image":
      return <ImageFile file={file} />;
    case "missing":
      return <MissingFile name={file.name} />;
    case "other":
      return <UnviewableFile file={file} />;
  }
}
