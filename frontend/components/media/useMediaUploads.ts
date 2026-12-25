import type { useMediaUploadsAddMutation } from "@/__generated__/useMediaUploadsAddMutation.graphql";
import type {
  MediaType,
  useMediaUploadsCreateMutation,
} from "@/__generated__/useMediaUploadsCreateMutation.graphql";
import type { useMediaUploadsDeleteMutation } from "@/__generated__/useMediaUploadsDeleteMutation.graphql";
import { useCallback, useEffect, useRef, useState } from "react";
import { graphql } from "react-relay";
import type { RecordSourceSelectorProxy } from "relay-runtime";
import { toRequestError, useRequest } from "@/src/request";
import {
  contentTypeOf,
  endingOf,
  useFileCheck,
  useLeaveWarning,
  useSendFile,
} from "./upload";

export type Upload = {
  key: number;
  file: File;
  /** Null as long as the user has to say what it is. */
  type: MediaType | null;
  /** From 0 to 1. */
  fraction: number;
  error: string | null;
  /** False if another try can't help. */
  canRetry: boolean;
};

export type UploadedRecord =
  useMediaUploadsAddMutation["response"]["setMediaRecordsForCourse"][number];

const SLIDES = new Set(["ppt", "pptx", "odp", "key"]);

/** Slides and texts can both be PDFs; only then the user is asked. */
function typeOf(file: File): MediaType | null {
  const contentType = contentTypeOf(file);
  if (contentType.startsWith("video/")) return "VIDEO";
  if (contentType.startsWith("audio/")) return "AUDIO";
  if (contentType.startsWith("image/")) return "IMAGE";
  if (contentType === "application/pdf") return null;
  return SLIDES.has(endingOf(file.name)) ? "PRESENTATION" : "DOCUMENT";
}

export function addMediaRecord(
  store: RecordSourceSelectorProxy,
  ownerId: string,
  recordId: string,
) {
  const owner = store.get(ownerId);
  const record = store.get(recordId);
  const records = owner?.getLinkedRecords("mediaRecords") ?? [];
  if (!owner || !record) return;
  if (records.some((other) => other?.getDataID() === recordId)) return;
  owner.setLinkedRecords([...records, record], "mediaRecords");
}

/** Uploads files as new media records and adds them to the course. */
export function useMediaUploads({
  courseId,
  userId,
  onUploaded,
}: {
  courseId: string;
  userId: string;
  onUploaded: (record: UploadedRecord) => void;
}) {
  const [uploads, setUploads] = useState<Upload[]>([]);
  const nextKey = useRef(1);
  /** What belongs to an upload but is not shown. */
  const running = useRef(
    new Map<number, { controller: AbortController; recordId?: string }>(),
  );
  const { check, ...rules } = useFileCheck();
  const send = useSendFile();

  const [create] = useRequest<useMediaUploadsCreateMutation>(graphql`
    mutation useMediaUploadsCreateMutation($input: CreateMediaRecordInput!) {
      createMediaRecord(input: $input) {
        id
      }
    }
  `);
  const [addToCourse] = useRequest<useMediaUploadsAddMutation>(graphql`
    mutation useMediaUploadsAddMutation($courseId: UUID!, $ids: [UUID!]!) {
      setMediaRecordsForCourse(courseId: $courseId, mediaRecordIds: $ids) {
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
  `);
  const [remove] = useRequest<useMediaUploadsDeleteMutation>(graphql`
    mutation useMediaUploadsDeleteMutation($id: UUID!) {
      deleteMediaRecord(id: $id)
    }
  `);

  const change = useCallback((key: number, changes: Partial<Upload>) => {
    setUploads((all) =>
      all.map((upload) =>
        upload.key === key ? { ...upload, ...changes } : upload,
      ),
    );
  }, []);

  async function start(key: number, file: File, type: MediaType) {
    const controller = new AbortController();
    const state: { controller: AbortController; recordId?: string } = {
      ...running.current.get(key),
      controller,
    };
    running.current.set(key, state);
    change(key, { type, fraction: 0, error: null });
    try {
      state.recordId ??= (
        await create({ input: { contentIds: [], name: file.name, type } })
      ).createMediaRecord.id;
      const { recordId } = state;
      await send(recordId, file, {
        signal: controller.signal,
        onProgress: (fraction) => change(key, { fraction }),
      });
      const { setMediaRecordsForCourse } = await addToCourse(
        { courseId, ids: [recordId] },
        (store) => {
          addMediaRecord(store, courseId, recordId);
          addMediaRecord(store, userId, recordId);
        },
      );
      const record = setMediaRecordsForCourse.find(({ id }) => id === recordId);
      running.current.delete(key);
      setUploads((all) => all.filter((upload) => upload.key !== key));
      if (record) onUploaded(record);
    } catch (error) {
      if (controller.signal.aborted) {
        // A record without a file is of no use to anybody.
        if (state.recordId) remove({ id: state.recordId }).catch(() => {});
        running.current.delete(key);
        return;
      }
      const { message, code } = toRequestError(error);
      change(key, {
        error: message,
        canRetry: code !== "FILE_TOO_LARGE" && code !== "FILE_TYPE_NOT_ALLOWED",
      });
    }
  }

  function add(files: readonly File[]) {
    for (const file of files) {
      const key = nextKey.current++;
      const type = typeOf(file);
      const error = check(file);
      setUploads((all) => [
        ...all,
        { key, file, type, fraction: 0, error, canRetry: false },
      ]);
      if (!error && type) void start(key, file, type);
    }
  }

  /** Stops an upload, or takes a failed one off the list. */
  function dismiss(key: number) {
    const state = running.current.get(key);
    const hasFailed = uploads.some(
      (upload) => upload.key === key && upload.error,
    );
    state?.controller.abort();
    if (hasFailed && state?.recordId) {
      remove({ id: state.recordId }).catch(() => {});
    }
    if (hasFailed) running.current.delete(key);
    setUploads((all) => all.filter((upload) => upload.key !== key));
  }

  const isBusy = uploads.some(({ type, error }) => type && !error);
  useLeaveWarning(isBusy);
  useEffect(() => {
    const all = running.current;
    return () => all.forEach(({ controller }) => controller.abort());
  }, []);

  return {
    ...rules,
    uploads,
    /** Files are being sent. */
    isBusy,
    add,
    start: (upload: Upload, type: MediaType) =>
      void start(upload.key, upload.file, type),
    dismiss,
    dismissAll: () => uploads.forEach(({ key }) => dismiss(key)),
  };
}
