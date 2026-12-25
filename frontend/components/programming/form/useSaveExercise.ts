import type { useSaveExerciseMutation } from "@/__generated__/useSaveExerciseMutation.graphql";
import { useRequest } from "@/src/request";
import { graphql } from "react-relay";

/** Changes the given settings of an exercise; the others stay. */
export function useSaveExercise() {
  // The page of the exercise loads everything again when it opens.
  const [run] = useRequest<useSaveExerciseMutation>(graphql`
    mutation useSaveExerciseMutation(
      $assessmentId: UUID!
      $input: UpdateProgrammingExerciseInput!
    ) {
      updateProgrammingExercise(assessmentId: $assessmentId, input: $input) {
        assessmentId
      }
    }
  `);
  return run;
}
