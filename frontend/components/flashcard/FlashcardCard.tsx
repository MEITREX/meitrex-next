import { EditFlashcardFragment$key } from "@/__generated__/EditFlashcardFragment.graphql";
import { mapRelayItemToItem } from "@/components/form-sections/item/ItemFormSection";
import ItemFormSectionPreview from "@/components/form-sections/item/ItemFormSectionPreview";
import { RenderRichText } from "@/components/RichTextEditor";
import { Card } from "@/components/ui/Card";
import { DeleteOutlined, EditOutlined } from "@mui/icons-material";
import { IconButton } from "@mui/material";
import { useFragment } from "react-relay";
import { FlashcardFragment } from "./EditFlashcard";

/** A flashcard as lecturers see it, with all its sides. */
export function FlashcardCard({
  title,
  flashcard,
  isBusy,
  onEdit,
  onDelete,
}: {
  title: string;
  flashcard: EditFlashcardFragment$key;
  isBusy: boolean;
  onEdit: () => void;
  onDelete: () => void;
}) {
  const data = useFragment(FlashcardFragment, flashcard);

  return (
    <Card
      as="li"
      tabIndex={-1}
      aria-label={title}
      aria-busy={isBusy}
      className="flex flex-col gap-4"
    >
      <div className="flex items-center">
        <h2 className="grow text-base font-medium">{title}</h2>
        <div className="-mr-2 flex">
          <IconButton
            aria-label={`Edit ${title}`}
            disabled={isBusy}
            onClick={onEdit}
          >
            <EditOutlined />
          </IconButton>
          <IconButton
            aria-label={`Delete ${title}`}
            disabled={isBusy}
            onClick={onDelete}
          >
            <DeleteOutlined />
          </IconButton>
        </div>
      </div>
      <dl className="grid grid-cols-1 gap-3 sm:grid-cols-2">
        {data.sides.map((side, i) => (
          <div key={i} className="min-w-0 rounded-box bg-surface-muted p-3">
            <dt className="mb-1 text-[13px] text-fg-muted wrap-anywhere">
              {side.label}
              {" · "}
              {side.isQuestion && side.isAnswer
                ? "question and answer"
                : side.isQuestion
                  ? "question"
                  : "answer"}
            </dt>
            <dd>
              <RenderRichText value={side.text} />
            </dd>
          </div>
        ))}
      </dl>
      <ItemFormSectionPreview item={mapRelayItemToItem(data)} />
    </Card>
  );
}
