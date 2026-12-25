import { PageError } from "@/components/PageError";
import { CreateExercise } from "@/components/programming/form/CreateExercise";
import { isUUID } from "@/src/utils";
import { useParams } from "@/src/navigation";

export default function NewProgrammingExercisePage() {
  const { courseId } = useParams<{ courseId: string }>();
  return isUUID(courseId) ? (
    <CreateExercise courseId={courseId} />
  ) : (
    <PageError message="Invalid course id." />
  );
}
