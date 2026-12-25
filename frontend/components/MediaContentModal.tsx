import type { MediaContentModal$key } from "@/__generated__/MediaContentModal.graphql";
import type { MediaContentModalCreateMutation } from "@/__generated__/MediaContentModalCreateMutation.graphql";
import type { MediaContentModalUpdateMutation } from "@/__generated__/MediaContentModalUpdateMutation.graphql";
import type { MediaRecordSelector$key } from "@/__generated__/MediaRecordSelector.graphql";
import { Form, FormSection } from "@/components/Form";
import { AppDialog } from "@/components/ui/AppDialog";
import { Add, Clear } from "@mui/icons-material";
import { Alert, Button, IconButton } from "@mui/material";
import { useState } from "react";
import { graphql, useFragment } from "react-relay";
import {
  ContentMetadataFormSection,
  type ContentMetadataPayload,
} from "./ContentMetadataFormSection";
import { toRequestError, useRequest } from "@/src/request";
import { MediaRecordIcon } from "./MediaRecordIcon";
import { type MediaRecord, MediaRecordSelector } from "./MediaRecordSelector";

type Props = {
  onClose: () => void;
  /** Called after the changes are saved, before `onClose`. */
  onSaved?: () => void;
  isOpen: boolean;
  /** The chapter of a new content. */
  chapterId?: string;
  _existingMediaContent?: MediaContentModal$key;
  _mediaRecords: MediaRecordSelector$key;
};

/** Dialog to add or edit a content with documents and videos. */
export function MediaContentModal(props: Props) {
  // Mounted anew each time, so that the form starts with the saved values.
  return props.isOpen ? <MediaContentDialog {...props} /> : null;
}

function MediaContentDialog({
  onClose,
  onSaved,
  _existingMediaContent,
  chapterId,
  _mediaRecords,
}: Props) {
  const existing = useFragment(
    graphql`
      fragment MediaContentModal on MediaContent {
        id
        __id
        metadata {
          name
          rewardPoints
          suggestedDate
          chapterId
          tagNames
        }
        mediaRecords {
          id
          __id
          name
          type
          contentType
          fileSize
          downloadUrl
          attachmentUrl
          contentIds
          suggestedTags
        }
      }
    `,
    _existingMediaContent ?? null,
  );

  const [metadata, setMetadata] = useState<ContentMetadataPayload | null>(
    existing?.metadata ?? null,
  );
  const [records, setRecords] = useState<MediaRecord[]>([
    ...(existing?.mediaRecords ?? []),
  ]);
  const [isSelectorOpen, setSelectorOpen] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [create, isCreating] = useRequest<MediaContentModalCreateMutation>(
    graphql`
      mutation MediaContentModalCreateMutation(
        $input: CreateContentMetadataInput!
        $records: [UUID!]!
      ) {
        createMediaContentAndLinkRecords(
          contentInput: { metadata: $input }
          mediaRecordIds: $records
        ) {
          __typename
          id
          ...ContentLinkFragment
          userProgressData {
            nextLearnDate
          }
          metadata {
            chapterId
            name
            rewardPoints
            suggestedDate
            tagNames
          }
          mediaRecords {
            id
            name
            type
            suggestedTags
          }
        }
      }
    `,
  );
  const [update, isUpdating] = useRequest<MediaContentModalUpdateMutation>(
    graphql`
      mutation MediaContentModalUpdateMutation(
        $contentId: UUID!
        $input: UpdateMediaContentInput!
        $records: [UUID!]!
      ) {
        mutateContent(contentId: $contentId) {
          updateMediaContent(input: $input) {
            __typename
            id
            ...ContentLinkFragment
            userProgressData {
              nextLearnDate
            }
            metadata {
              chapterId
              name
              rewardPoints
              suggestedDate
              tagNames
            }
          }
        }
        setLinkedMediaRecordsForContent(
          contentId: $contentId
          mediaRecordIds: $records
        ) {
          id
        }
      }
    `,
  );
  const isSaving = isCreating || isUpdating;

  async function save() {
    if (!metadata) return;
    setError(null);
    const recordIds = records.map(({ id }) => id);
    try {
      if (existing) {
        await update(
          {
            contentId: existing.id,
            input: {
              metadata: {
                chapterId: existing.metadata.chapterId,
                ...metadata,
              },
            },
            records: recordIds,
          },
          (store) =>
            store.get(existing.__id)?.setLinkedRecords(
              records.flatMap((record) => store.get(record.__id) ?? []),
              "mediaRecords",
            ),
        );
      } else {
        await create(
          {
            input: { chapterId: chapterId!, type: "MEDIA", ...metadata },
            records: recordIds,
          },
          (store) => {
            const chapter = store.get(chapterId!);
            const contents = chapter?.getLinkedRecords("contents");
            const added = store.getRootField(
              "createMediaContentAndLinkRecords",
            );
            if (added) {
              chapter?.setLinkedRecords(
                [...(contents ?? []), added],
                "contents",
              );
            }
          },
        );
      }
      onSaved?.();
      onClose();
    } catch (caught) {
      setError(toRequestError(caught).message);
    }
  }

  return (
    <>
      <AppDialog
        open
        size="md"
        title={existing ? "Edit media" : "Add media"}
        onClose={onClose}
        actions={
          <>
            <Button onClick={onClose}>Cancel</Button>
            <Button
              variant="contained"
              disabled={!metadata || isSaving}
              onClick={save}
            >
              {isSaving ? "Saving" : existing ? "Save" : "Add"}
            </Button>
          </>
        }
      >
        {error && (
          <Alert severity="error" onClose={() => setError(null)} sx={{ mb: 2 }}>
            {error}
          </Alert>
        )}
        <Form>
          <ContentMetadataFormSection
            suggestedTags={[
              ...new Set(records.flatMap((record) => record.suggestedTags)),
            ]}
            metadata={metadata}
            onChange={setMetadata}
          />
          <FormSection title="Files">
            {records.length > 0 && (
              <ul className="w-full divide-y divide-line">
                {records.map((record) => (
                  <li key={record.id} className="flex items-center gap-2.5">
                    <MediaRecordIcon type={record.type} />
                    <span className="min-w-0 grow py-1 wrap-anywhere">
                      {record.name}
                    </span>
                    <IconButton
                      aria-label={`Remove ${record.name} from this content`}
                      onClick={() =>
                        setRecords((all) =>
                          all.filter(({ id }) => id !== record.id),
                        )
                      }
                    >
                      <Clear />
                    </IconButton>
                  </li>
                ))}
              </ul>
            )}
            <Button
              variant="outlined"
              startIcon={<Add />}
              onClick={() => setSelectorOpen(true)}
            >
              Add files
            </Button>
          </FormSection>
        </Form>
      </AppDialog>
      <MediaRecordSelector
        isOpen={isSelectorOpen}
        onClose={() => setSelectorOpen(false)}
        mode="multiple"
        _mediaRecords={_mediaRecords}
        selectedRecords={records}
        setSelectedRecords={setRecords}
      />
    </>
  );
}
