import type { EditFlashcardAddMutation } from "@/__generated__/EditFlashcardAddMutation.graphql";
import {
  EditFlashcardFragment$data,
  EditFlashcardFragment$key,
} from "@/__generated__/EditFlashcardFragment.graphql";
import type { EditFlashcardMutation } from "@/__generated__/EditFlashcardMutation.graphql";
import { allSkillsQuery } from "@/__generated__/allSkillsQuery.graphql";
import { Form, FormSection } from "@/components/Form";
import ItemFormSection, {
  type CreateItem,
  type Item,
  mapRelayItemToItem,
} from "@/components/form-sections/item/ItemFormSection";
import { errorText } from "@/src/request";
import { ListEntry, listControls } from "@/components/quiz/forms/ListEntry";
import { serializeToText } from "@/components/rich-text/slateText";
import { AppDialog } from "@/components/ui/AppDialog";
import { useConfirmation } from "@/src/useConfirmation";
import { Add } from "@mui/icons-material";
import {
  Alert,
  Button,
  Checkbox,
  FormControlLabel,
  TextField,
} from "@mui/material";
import { useState } from "react";
import {
  graphql,
  type PreloadedQuery,
  useFragment,
  useMutation,
} from "react-relay";

/** The name is used by the item form, which imports the generated types. */
export const FlashcardFragment = graphql`
  fragment EditFlashcardFragment on Flashcard {
    itemId
    sides {
      label
      text
      isAnswer
      isQuestion
    }
    item {
      id
      associatedBloomLevels
      associatedSkills {
        id
        skillName
        skillCategory
        isCustomSkill
      }
    }
  }
`;

type SideDraft = {
  key: number;
  label: string;
  text: string;
  isQuestion: boolean;
  isAnswer: boolean;
};

const width = { width: { xs: "100%", sm: 560 }, maxWidth: "100%" };

let lastKey = 0;
const newSide = (label: "Question" | "Answer"): SideDraft => ({
  key: ++lastKey,
  label,
  text: "",
  isQuestion: label === "Question",
  isAnswer: label === "Answer",
});

function toDrafts(sides: EditFlashcardFragment$data["sides"]): SideDraft[] {
  return sides.map((side) => ({
    ...side,
    text: serializeToText(side.text),
    key: ++lastKey,
  }));
}

/** Dialog to edit a flashcard, or to add one if there is none yet. */
export function EditFlashcard({
  flashcard,
  assessmentId,
  allSkillsQueryRef,
  onSaved,
  onClose,
}: {
  flashcard: EditFlashcardFragment$key | null;
  assessmentId: string;
  allSkillsQueryRef: PreloadedQuery<allSkillsQuery> | undefined | null;
  onSaved: () => void;
  onClose: () => void;
}) {
  const data = useFragment(FlashcardFragment, flashcard);
  const [initial] = useState(() => ({
    sides: data
      ? toDrafts(data.sides)
      : [newSide("Question"), newSide("Answer")],
    item: data
      ? mapRelayItemToItem(data)
      : ({ associatedBloomLevels: [], associatedSkills: [] } as CreateItem),
  }));
  const [sides, setSides] = useState(initial.sides);
  const [item, setItem] = useState<Item | CreateItem>(initial.item);
  const [error, setError] = useState<string | null>(null);
  const confirm = useConfirmation();

  const [add, isAdding] = useMutation<EditFlashcardAddMutation>(graphql`
    mutation EditFlashcardAddMutation(
      $flashcard: CreateFlashcardInputWithoutItem!
      $assessmentId: UUID!
      $item: CreateItemInput!
    ) {
      mutateFlashcardSet(assessmentId: $assessmentId) {
        createFlashcard(
          flashcardInput: $flashcard
          assessmentId: $assessmentId
          item: $item
        ) {
          flashcard {
            itemId
          }
        }
      }
    }
  `);
  const [update, isUpdating] = useMutation<EditFlashcardMutation>(graphql`
    mutation EditFlashcardMutation(
      $flashcard: UpdateFlashcardInput!
      $assessmentId: UUID!
      $item: ItemInput!
    ) {
      mutateFlashcardSet(assessmentId: $assessmentId) {
        updateFlashcard(
          flashcardInput: $flashcard
          assessmentId: $assessmentId
          item: $item
        ) {
          flashcard {
            itemId
          }
        }
      }
    }
  `);
  const isSaving = isAdding || isUpdating;
  const problems = findProblems(sides);

  function handleSave() {
    setError(null);
    const input = sides.map(({ key, label, ...side }) => ({
      ...side,
      label: label.trim(),
    }));
    const callbacks = {
      onCompleted() {
        onSaved();
        onClose();
      },
      onError: (error: Error) => setError(errorText(error)),
    };
    if (data) {
      update({
        variables: {
          assessmentId,
          item,
          flashcard: { itemId: data.itemId, sides: input },
        },
        ...callbacks,
      });
    } else {
      add({
        variables: { assessmentId, item, flashcard: { sides: input } },
        ...callbacks,
      });
    }
  }

  async function handleClose() {
    if (isSaving) return;
    const isChanged = sides !== initial.sides || item !== initial.item;
    if (
      !isChanged ||
      (await confirm({
        title: "Discard your changes?",
        message: "This card has changes that are not saved.",
        confirmText: "Discard",
      }))
    ) {
      onClose();
    }
  }

  const change = (key: number, fields: Partial<SideDraft>) =>
    setSides((prev) =>
      prev.map((side) => (side.key === key ? { ...side, ...fields } : side)),
    );

  return (
    <AppDialog
      open
      size="md"
      title={data ? "Edit card" : "Add card"}
      onClose={handleClose}
      actions={
        <>
          <Button disabled={isSaving} onClick={handleClose}>
            Cancel
          </Button>
          <Button
            variant="contained"
            disabled={problems.length > 0}
            loading={isSaving}
            onClick={handleSave}
          >
            Save
          </Button>
        </>
      }
    >
      <Form>
        <FormSection
          title="Sides *"
          subtitle="Students see the first question side and recall the answer sides. A side can be both."
        >
          {sides.map((side, i) => (
            <ListEntry
              key={side.key}
              title={`Side ${i + 1}`}
              {...listControls(sides, i, setSides)}
            >
              <TextField
                label="Label"
                required
                value={side.label}
                onChange={(event) =>
                  change(side.key, { label: event.target.value })
                }
                slotProps={{ htmlInput: { maxLength: 255 } }}
                sx={width}
              />
              <TextField
                label="Text"
                required
                multiline
                minRows={2}
                value={side.text}
                onChange={(event) =>
                  change(side.key, { text: event.target.value })
                }
                sx={width}
              />
              <div className="flex flex-wrap">
                <FormControlLabel
                  label="Question"
                  control={
                    <Checkbox
                      checked={side.isQuestion}
                      onChange={(_, isQuestion) =>
                        change(side.key, { isQuestion })
                      }
                    />
                  }
                />
                <FormControlLabel
                  label="Answer"
                  control={
                    <Checkbox
                      checked={side.isAnswer}
                      onChange={(_, isAnswer) => change(side.key, { isAnswer })}
                    />
                  }
                />
              </div>
            </ListEntry>
          ))}
          <Button
            startIcon={<Add />}
            onClick={() => setSides((prev) => [...prev, newSide("Answer")])}
          >
            Add side
          </Button>
        </FormSection>
        <ItemFormSection
          operation="edit"
          item={item}
          setItem={setItem}
          allSkillsQueryRef={allSkillsQueryRef}
        />
      </Form>
      <div className="mt-4 flex flex-col gap-2">
        {problems.length > 0 && (
          <Alert severity="info">
            To save the card:
            <ul className="list-disc pl-4">
              {problems.map((problem) => (
                <li key={problem}>{problem}</li>
              ))}
            </ul>
          </Alert>
        )}
        {error && <Alert severity="error">{error}</Alert>}
      </div>
    </AppDialog>
  );
}

function findProblems(sides: SideDraft[]): string[] {
  const problems = [
    sides.length < 2 && "Add at least two sides.",
    sides.some(({ label, text }) => !label.trim() || !text.trim()) &&
      "Fill in the label and the text of every side.",
    sides.some(({ isQuestion, isAnswer }) => !isQuestion && !isAnswer) &&
      "Mark every side as question, answer or both.",
    !sides.some(({ isQuestion }) => isQuestion) &&
      "Mark at least one side as question.",
    !sides.some(({ isAnswer }) => isAnswer) &&
      "Mark at least one side as answer.",
  ];
  return problems.filter((problem) => problem !== false);
}
