import type { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import { AllSkillQuery } from "@/components/form-sections/item/allSkillsQuery";
import { Form } from "@/components/Form";
import ItemFormSection, {
  type CreateItem,
} from "@/components/form-sections/item/ItemFormSection";
import { LoadingState } from "@/components/ui/LoadingState";
import { type Dispatch, type SetStateAction, Suspense, useEffect } from "react";
import { useQueryLoader } from "react-relay";

/** Skills and Bloom levels of one item. */
export function PartSkills({
  courseId,
  skills,
  onChange,
  required = false,
  isInForm = false,
}: {
  courseId: string;
  skills: CreateItem;
  onChange: Dispatch<SetStateAction<CreateItem>>;
  required?: boolean;
  /** If there is a `Form` around it already. */
  isInForm?: boolean;
}) {
  const [queryRef, loadQuery] = useQueryLoader<allSkillsQuery>(AllSkillQuery);

  useEffect(() => {
    loadQuery({ courseId });
  }, [courseId, loadQuery]);

  const section = (
    <ItemFormSection
      operation="create"
      item={skills}
      setItem={onChange}
      allSkillsQueryRef={queryRef}
      required={required}
    />
  );

  return (
    <Suspense fallback={<LoadingState label="Loading skills" />}>
      {isInForm ? section : <Form>{section}</Form>}
    </Suspense>
  );
}
