import type { SectionDialogCreateMutation } from "@/__generated__/SectionDialogCreateMutation.graphql";
import type { SectionDialogRenameMutation } from "@/__generated__/SectionDialogRenameMutation.graphql";
import { DialogBase } from "@/components/DialogBase";
import {
  dialogSections,
  validationSchema,
} from "@/components/dialogs/sectionDialog";
import { useState } from "react";
import { graphql, useMutation } from "react-relay";

/** Adds a section to a chapter, or renames the given one. */
export function SectionDialog({
  chapterId,
  section,
  onClose,
}: {
  chapterId: string;
  section?: { readonly id: string; readonly name: string };
  onClose: () => void;
}) {
  const [error, setError] = useState<Error | null>(null);
  const [createSection, isCreating] = useMutation<SectionDialogCreateMutation>(
    graphql`
      mutation SectionDialogCreateMutation($input: CreateSectionInput!) {
        createSection(input: $input) {
          id
          name
          stages {
            id
            position
            requiredContents {
              id
            }
            optionalContents {
              id
            }
          }
        }
      }
    `,
  );
  const [renameSection, isRenaming] = useMutation<SectionDialogRenameMutation>(
    graphql`
      mutation SectionDialogRenameMutation($sectionId: UUID!, $name: String!) {
        mutateSection(sectionId: $sectionId) {
          updateSectionName(name: $name) {
            id
            name
          }
        }
      }
    `,
  );

  function handleSubmit({ name }: { name: string }) {
    setError(null);
    const callbacks = { onCompleted: onClose, onError: setError };
    if (section) {
      renameSection({
        variables: { sectionId: section.id, name },
        ...callbacks,
      });
      return;
    }
    createSection({
      variables: { input: { chapterId, name } },
      ...callbacks,
      updater(store) {
        const chapter = store.get(chapterId);
        const created = store.getRootField("createSection");
        const sections = chapter?.getLinkedRecords("sections");
        if (!chapter || !created || !sections) return;
        // The server may already have linked it.
        if (sections.some((x) => x?.getDataID() === created.getDataID()))
          return;
        chapter.setLinkedRecords([...sections, created], "sections");
      },
    });
  }

  return (
    <DialogBase
      open
      title={section ? "Rename section" : "Add section"}
      sections={dialogSections}
      initialValues={{ name: section?.name ?? "" }}
      validationSchema={validationSchema}
      onSubmit={handleSubmit}
      onClose={onClose}
      error={error}
      clearError={() => setError(null)}
      inProgress={isCreating || isRenaming}
    />
  );
}
