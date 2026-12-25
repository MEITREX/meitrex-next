import type {
  MediaRecordSelector$data,
  MediaRecordSelector$key,
} from "@/__generated__/MediaRecordSelector.graphql";
import type { MediaRecordSelectorAddMutation } from "@/__generated__/MediaRecordSelectorAddMutation.graphql";
import type { MediaRecordSelectorDeleteMutation } from "@/__generated__/MediaRecordSelectorDeleteMutation.graphql";
import type { MediaRecordSelectorRemoveMutation } from "@/__generated__/MediaRecordSelectorRemoveMutation.graphql";
import { AppDialog } from "@/components/ui/AppDialog";
import { EmptyState } from "@/components/ui/EmptyState";
import { useConfirmation } from "@/src/useConfirmation";
import {
  Add,
  Clear,
  DeleteOutlined,
  DownloadOutlined,
  FileUploadOutlined,
  RemoveCircleOutlined,
  Search,
} from "@mui/icons-material";
import {
  Button,
  Checkbox,
  IconButton,
  InputAdornment,
  TextField,
  Tooltip,
} from "@mui/material";
import { type ReactNode, Suspense, useState } from "react";
import { useDropzone } from "react-dropzone";
import toast from "react-hot-toast";
import { graphql, useFragment } from "react-relay";
import { downloadLink } from "./media/DownloadButton";
import { formatFileSize } from "./media/format";
import { toRequestError, useRequest } from "@/src/request";
import { UploadBar } from "./media/StaffFiles";
import {
  addMediaRecord,
  type Upload,
  useMediaUploads,
} from "./media/useMediaUploads";
import { MediaRecordIcon } from "./MediaRecordIcon";

export type MediaRecord =
  MediaRecordSelector$data["currentUserInfo"]["mediaRecords"][0];

type Props = {
  _mediaRecords: MediaRecordSelector$key;
  isOpen: boolean;
  onClose: () => void;
} & (
  | {
      mode: "multiple";
      selectedRecords: MediaRecord[];
      setSelectedRecords: (
        val: MediaRecord[] | ((val: MediaRecord[]) => MediaRecord[]),
      ) => void;
    }
  | {
      mode: "single";
      onSelect: (val: MediaRecord) => void;
    }
);

/** Dialog to choose files of the course, or to upload new ones. */
export function MediaRecordSelector(props: Props) {
  if (!props.isOpen) return null;
  return (
    <Suspense fallback={null}>
      <SelectorDialog {...props} />
    </Suspense>
  );
}

function SelectorDialog({ _mediaRecords, onClose, ...props }: Props) {
  const { currentUserInfo: user, coursesByIds } = useFragment(
    graphql`
      fragment MediaRecordSelector on Query {
        coursesByIds(ids: [$courseId]) {
          id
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
        currentUserInfo {
          id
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
      }
    `,
    _mediaRecords,
  );
  const course = coursesByIds[0];
  const isMultiple = props.mode === "multiple";
  const selectedIds = new Set(
    props.mode === "multiple" ? props.selectedRecords.map(({ id }) => id) : [],
  );

  function select(record: MediaRecord) {
    if (props.mode === "single") {
      props.onSelect(record);
      return;
    }
    props.setSelectedRecords((all) =>
      all.some(({ id }) => id === record.id) ? all : [...all, record],
    );
  }

  function unselect(id: string) {
    if (props.mode === "single") return;
    props.setSelectedRecords((all) => all.filter((other) => other.id !== id));
  }

  const uploads = useMediaUploads({
    courseId: course.id,
    userId: user.id,
    onUploaded: select,
  });

  const confirm = useConfirmation();
  async function handleClose() {
    if (uploads.isBusy) {
      const isSure = await confirm({
        title: "Stop uploads",
        confirmText: "Stop",
        message: "Files are still being uploaded. Close anyway and stop them?",
      });
      if (!isSure) return;
    }
    uploads.dismissAll();
    onClose();
  }

  const [search, setSearch] = useState("");
  const matches = ({ name }: MediaRecord) =>
    name.toLowerCase().includes(search.trim().toLowerCase());
  const courseRecordIds = new Set(course.mediaRecords.map(({ id }) => id));
  const inCourse = course.mediaRecords.filter(matches);
  const elsewhere = user.mediaRecords.filter(
    (record) => !courseRecordIds.has(record.id) && matches(record),
  );

  return (
    <AppDialog
      open
      size="md"
      title={isMultiple ? "Choose files" : "Choose a file"}
      onClose={handleClose}
      actions={
        isMultiple && (
          <Button variant="contained" onClick={handleClose}>
            Done
          </Button>
        )
      }
    >
      <div className="flex flex-col gap-4 pt-1">
        <DropArea
          accept={uploads.accept}
          rules={uploads.rules}
          multiple={isMultiple}
          onFiles={uploads.add}
        />
        {uploads.uploads.length > 0 && (
          <ul className="flex flex-col gap-2" aria-label="Uploads">
            {uploads.uploads.map((upload) => (
              <UploadItem
                key={upload.key}
                upload={upload}
                onStart={(type) => uploads.start(upload, type)}
                onDismiss={() => uploads.dismiss(upload.key)}
              />
            ))}
          </ul>
        )}
        <TextField
          type="search"
          size="small"
          fullWidth
          placeholder="Search files"
          value={search}
          onChange={(event) => setSearch(event.target.value)}
          slotProps={{
            htmlInput: { "aria-label": "Search files" },
            input: {
              startAdornment: (
                <InputAdornment position="start">
                  <Search />
                </InputAdornment>
              ),
            },
          }}
        />
        {inCourse.length === 0 && (
          <EmptyState
            title={search.trim() ? "Nothing found" : "No files in this course"}
          />
        )}
        <ul className="flex flex-col divide-y divide-line">
          {inCourse.map((record) => (
            <RecordItem
              key={record.id}
              record={record}
              isSelected={isMultiple ? selectedIds.has(record.id) : undefined}
              onToggle={() =>
                selectedIds.has(record.id)
                  ? unselect(record.id)
                  : select(record)
              }
              onDeleted={() => unselect(record.id)}
              action={
                <RemoveFromCourse
                  courseId={course.id}
                  record={record}
                  onRemoved={() => unselect(record.id)}
                />
              }
            />
          ))}
        </ul>
        {elsewhere.length > 0 && (
          <section>
            <h3 className="font-medium">Your files outside this course</h3>
            <ul className="flex flex-col divide-y divide-line">
              {elsewhere.map((record) => (
                <RecordItem
                  key={record.id}
                  record={record}
                  action={
                    <AddToCourse
                      courseId={course.id}
                      record={record}
                      onAdded={() => isMultiple && select(record)}
                    />
                  }
                />
              ))}
            </ul>
          </section>
        )}
      </div>
    </AppDialog>
  );
}

function DropArea({
  accept,
  rules,
  multiple,
  onFiles,
}: {
  accept: string | undefined;
  rules: string;
  multiple: boolean;
  onFiles: (files: readonly File[]) => void;
}) {
  const { getRootProps, getInputProps, isDragActive } = useDropzone({
    multiple,
    // Files that are not allowed get an own message, so all are taken here.
    onDrop: (files) => onFiles(files),
  });

  return (
    <div
      {...getRootProps({ role: "button" })}
      className={`flex min-h-24 cursor-pointer items-center gap-4 rounded-box border border-dashed p-4 ${
        isDragActive
          ? "border-primary bg-primary-soft"
          : "border-line-strong bg-surface-muted hover:bg-surface-hover"
      }`}
    >
      <input {...getInputProps({ accept })} />
      <FileUploadOutlined className="flex-none text-fg-muted" />
      <div className="min-w-0">
        <p className="font-medium">
          {isDragActive ? (
            "Drop the files here"
          ) : (
            <>
              Upload {multiple ? "files" : "a file"}
              <span className="font-normal pointer-coarse:hidden">
                {" "}
                or drop {multiple ? "them" : "it"} here
              </span>
            </>
          )}
        </p>
        {rules && (
          <p className="text-[13px]/[18px] wrap-anywhere text-fg-muted">
            {rules}
          </p>
        )}
      </div>
    </div>
  );
}

function UploadItem({
  upload: { file, type, fraction, error, canRetry },
  onStart,
  onDismiss,
}: {
  upload: Upload;
  onStart: (type: NonNullable<Upload["type"]>) => void;
  onDismiss: () => void;
}) {
  return (
    <li className="flex flex-col gap-2 rounded-box border border-line-strong p-3">
      <div className="flex items-center gap-2">
        <span className="min-w-0 grow wrap-anywhere">
          {file.name}{" "}
          <span className="text-sm whitespace-nowrap text-fg-muted">
            {formatFileSize(file.size)}
          </span>
        </span>
        <IconButton
          aria-label={`${error ? "Remove" : "Cancel upload of"} ${file.name}`}
          onClick={onDismiss}
        >
          <Clear />
        </IconButton>
      </div>
      {error ? (
        <div className="flex flex-wrap items-center gap-2">
          <p role="alert" className="min-w-0 text-sm text-error">
            {error}
          </p>
          {canRetry && type && (
            <Button size="small" onClick={() => onStart(type)}>
              Try again
            </Button>
          )}
        </div>
      ) : type ? (
        <UploadBar name={file.name} fraction={fraction} />
      ) : (
        <div className="flex flex-wrap items-center gap-2">
          <p className="text-sm text-fg-muted">What is this PDF?</p>
          <Button
            size="small"
            variant="outlined"
            onClick={() => onStart("PRESENTATION")}
          >
            Slides
          </Button>
          <Button
            size="small"
            variant="outlined"
            onClick={() => onStart("DOCUMENT")}
          >
            Document
          </Button>
        </div>
      )}
    </li>
  );
}

function RecordItem({
  record,
  isSelected,
  onToggle,
  onDeleted,
  action,
}: {
  record: MediaRecord;
  /** Undefined if a click chooses the file at once. */
  isSelected?: boolean;
  onToggle?: () => void;
  onDeleted?: () => void;
  action?: ReactNode;
}) {
  const { id, name, type, fileSize, attachmentUrl, contentIds } = record;
  const confirm = useConfirmation();
  const [remove, isDeleting] = useRequest<MediaRecordSelectorDeleteMutation>(
    graphql`
      mutation MediaRecordSelectorDeleteMutation($id: UUID!) {
        deleteMediaRecord(id: $id)
      }
    `,
  );

  async function handleDelete() {
    const uses = contentIds.length;
    const isSure = await confirm({
      title: "Delete file",
      confirmText: "Delete",
      severity: "error",
      message: `Delete “${name}” everywhere?${
        uses > 0
          ? ` It is used in ${uses} ${uses === 1 ? "content" : "contents"}.`
          : ""
      } This can't be undone.`,
    });
    if (!isSure) return;
    try {
      await remove({ id }, (store) => store.delete(id));
      onDeleted?.();
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  const label = (
    <>
      {isSelected !== undefined && (
        <Checkbox
          checked={isSelected}
          onChange={onToggle}
          slotProps={{ input: { "aria-label": name } }}
        />
      )}
      <MediaRecordIcon type={type} />
      <span className="min-w-0">
        <span className="block wrap-anywhere">{name}</span>
        <span className="block text-[13px]/[18px] text-fg-muted">
          {fileSize != null ? formatFileSize(fileSize) : "No file yet"}
        </span>
      </span>
    </>
  );
  const labelClasses =
    "flex min-h-14 min-w-0 flex-1 basis-52 items-center gap-2.5 rounded-control py-1 text-left";

  return (
    <li className="flex flex-wrap items-center gap-x-1">
      {isSelected !== undefined ? (
        <label
          className={`${labelClasses} cursor-pointer hover:bg-surface-hover`}
        >
          {label}
        </label>
      ) : onToggle ? (
        <button
          type="button"
          onClick={onToggle}
          className={`${labelClasses} px-2 hover:bg-surface-hover`}
        >
          {label}
        </button>
      ) : (
        <div className={labelClasses}>{label}</div>
      )}
      <div className="ml-auto flex items-center">
        {action}
        <Tooltip title="Download">
          <span>
            <IconButton
              aria-label={`Download ${name}`}
              {...downloadLink(attachmentUrl)}
            >
              <DownloadOutlined />
            </IconButton>
          </span>
        </Tooltip>
        <Tooltip title="Delete">
          <span>
            <IconButton
              aria-label={`Delete ${name}`}
              disabled={isDeleting}
              onClick={handleDelete}
            >
              <DeleteOutlined />
            </IconButton>
          </span>
        </Tooltip>
      </div>
    </li>
  );
}

/** Also for files of other courses, which only administrators of all of them can delete. */
function RemoveFromCourse({
  courseId,
  record: { id, name },
  onRemoved,
}: {
  courseId: string;
  record: MediaRecord;
  onRemoved: () => void;
}) {
  const confirm = useConfirmation();
  const [remove, isRemoving] = useRequest<MediaRecordSelectorRemoveMutation>(
    graphql`
      mutation MediaRecordSelectorRemoveMutation($courseId: UUID!, $id: UUID!) {
        removeMediaRecordsFromCourse(courseId: $courseId, mediaRecordIds: [$id])
      }
    `,
  );

  async function handleRemove() {
    const isSure = await confirm({
      title: "Remove file from this course",
      confirmText: "Remove",
      message: `Remove “${name}” from this course and all its contents? Other courses keep it.`,
    });
    if (!isSure) return;
    try {
      await remove({ courseId, id }, (store) => {
        const course = store.get(courseId);
        const records = course?.getLinkedRecords("mediaRecords");
        course?.setLinkedRecords(
          records?.filter((record) => record?.getDataID() !== id),
          "mediaRecords",
        );
      });
      onRemoved();
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  return (
    <Tooltip title="Remove from this course">
      <span>
        <IconButton
          aria-label={`Remove ${name} from this course`}
          disabled={isRemoving}
          onClick={handleRemove}
        >
          <RemoveCircleOutlined />
        </IconButton>
      </span>
    </Tooltip>
  );
}

function AddToCourse({
  courseId,
  record: { id, name },
  onAdded,
}: {
  courseId: string;
  record: MediaRecord;
  onAdded: () => void;
}) {
  const [add, isAdding] = useRequest<MediaRecordSelectorAddMutation>(graphql`
    mutation MediaRecordSelectorAddMutation($courseId: UUID!, $id: UUID!) {
      setMediaRecordsForCourse(courseId: $courseId, mediaRecordIds: [$id]) {
        id
      }
    }
  `);

  return (
    <Button
      size="small"
      startIcon={<Add />}
      aria-label={`Add ${name} to this course`}
      disabled={isAdding}
      onClick={async () => {
        try {
          await add({ courseId, id }, (store) =>
            addMediaRecord(store, courseId, id),
          );
          onAdded();
        } catch (error) {
          toast.error(toRequestError(error).message);
        }
      }}
    >
      Add to course
    </Button>
  );
}
