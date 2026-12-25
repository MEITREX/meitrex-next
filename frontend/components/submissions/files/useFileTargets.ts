import type { useFileTargetsConfirmMutation } from "@/__generated__/useFileTargetsConfirmMutation.graphql";
import type { useFileTargetsCreateExerciseFileMutation } from "@/__generated__/useFileTargetsCreateExerciseFileMutation.graphql";
import type { useFileTargetsCreateSolutionFileMutation } from "@/__generated__/useFileTargetsCreateSolutionFileMutation.graphql";
import type { useFileTargetsCreateSolutionMutation } from "@/__generated__/useFileTargetsCreateSolutionMutation.graphql";
import type { useFileTargetsDeleteExerciseFileMutation } from "@/__generated__/useFileTargetsDeleteExerciseFileMutation.graphql";
import type { useFileTargetsDeleteSolutionFileMutation } from "@/__generated__/useFileTargetsDeleteSolutionFileMutation.graphql";
import { RequestError, useRequest } from "@/src/request";
import { useRef } from "react";
import { graphql } from "react-relay";
import type { UploadTarget } from "./uploadFile";

type CreatedFile = { readonly id: string; readonly uploadUrl?: string | null };

function withAddress(file: CreatedFile | null | undefined) {
  if (!file?.uploadUrl) {
    throw new RequestError("The server gave no address to upload to.");
  }
  return { id: file.id, uploadUrl: file.uploadUrl };
}

function useConfirmUpload() {
  const [confirm] = useRequest<useFileTargetsConfirmMutation>(graphql`
    mutation useFileTargetsConfirmMutation($fileId: UUID!) {
      confirmSubmissionFileUpload(fileId: $fileId) {
        id
        uploaded
      }
    }
  `);
  return (fileId: string) => confirm({ fileId });
}

/** Files that lecturers provide with an exercise. */
export function useExerciseFiles(assessmentId: string): UploadTarget {
  const confirm = useConfirmUpload();
  const [create] = useRequest<useFileTargetsCreateExerciseFileMutation>(graphql`
    mutation useFileTargetsCreateExerciseFileMutation(
      $assessmentId: UUID!
      $fileSize: Float!
      $name: String!
    ) {
      createExerciseFile(
        assessmentId: $assessmentId
        fileSize: $fileSize
        name: $name
      ) {
        id
        uploadUrl
      }
    }
  `);
  const [remove] = useRequest<useFileTargetsDeleteExerciseFileMutation>(graphql`
    mutation useFileTargetsDeleteExerciseFileMutation(
      $assessmentId: UUID!
      $fileId: UUID!
    ) {
      deleteExerciseFile(assessmentId: $assessmentId, fileId: $fileId) {
        id
      }
    }
  `);

  return {
    create: async (name, fileSize) =>
      withAddress(
        (await create({ assessmentId, fileSize, name })).createExerciseFile,
      ),
    confirm,
    remove: (fileId) => remove({ assessmentId, fileId }),
  };
}

/** Files that a student hands in. The first one starts the hand-in. */
export function useSolutionFiles(
  courseId: string,
  assessmentId: string,
  solutionId: string | undefined,
): UploadTarget {
  // several files can be waiting while the first one starts the hand-in
  const startedId = useRef<string>(undefined);
  const confirm = useConfirmUpload();
  const [start] = useRequest<useFileTargetsCreateSolutionMutation>(graphql`
    mutation useFileTargetsCreateSolutionMutation(
      $solution: InputSubmissionSolution!
    ) {
      uploadSolution(solution: $solution) {
        id
      }
    }
  `);
  const [create] = useRequest<useFileTargetsCreateSolutionFileMutation>(graphql`
    mutation useFileTargetsCreateSolutionFileMutation(
      $assessmentId: UUID!
      $fileSize: Float!
      $name: String!
      $solutionId: UUID!
    ) {
      createSolutionFile(
        assessmentId: $assessmentId
        fileSize: $fileSize
        name: $name
        solutionId: $solutionId
      ) {
        id
        uploadUrl
      }
    }
  `);
  const [remove] = useRequest<useFileTargetsDeleteSolutionFileMutation>(graphql`
    mutation useFileTargetsDeleteSolutionFileMutation(
      $fileId: UUID!
      $solutionId: UUID!
    ) {
      deleteSolutionFile(fileId: $fileId, solutionId: $solutionId) {
        id
      }
    }
  `);

  async function getSolutionId() {
    const known = solutionId ?? startedId.current;
    if (known) return known;
    const { uploadSolution } = await start({
      solution: { courseId, submissionExerciseId: assessmentId },
    });
    if (!uploadSolution.id) {
      throw new RequestError("The hand-in could not be started.");
    }
    startedId.current = uploadSolution.id;
    return uploadSolution.id;
  }

  return {
    create: async (name, fileSize) =>
      withAddress(
        (
          await create({
            assessmentId,
            fileSize,
            name,
            solutionId: await getSolutionId(),
          })
        ).createSolutionFile,
      ),
    confirm,
    remove: async (fileId) =>
      remove({ fileId, solutionId: await getSolutionId() }),
  };
}
