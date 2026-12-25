import { PageError } from "@/components/PageError";
import { EditExercise } from "@/components/programming/form/EditExercise";
import { isUUID } from "@/src/utils";
import { useParams } from "@/src/navigation";

export default function EditProgrammingExercisePage() {
  const { courseId, assessmentId } = useParams<{
    courseId: string;
    assessmentId: string;
  }>();
  return isUUID(courseId) && isUUID(assessmentId) ? (
    <EditExercise courseId={courseId} assessmentId={assessmentId} />
  ) : (
    <PageError message="Invalid address." />
  );
}
