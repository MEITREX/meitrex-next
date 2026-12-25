import { FlashcardHeaderDeleteFlashcardSetMutation$data } from "@/__generated__/FlashcardHeaderDeleteFlashcardSetMutation.graphql";
import { QuizHeaderDeleteQuizMutation$data } from "@/__generated__/QuizHeaderDeleteQuizMutation.graphql";
import { RecordSourceSelectorProxy } from "relay-runtime";

type Data =
  | FlashcardHeaderDeleteFlashcardSetMutation$data
  | QuizHeaderDeleteQuizMutation$data;
export const updaterSetDelete =
  (courseId: string) =>
  (store: RecordSourceSelectorProxy, data: Data | null | undefined) => {
    if (!data) return;

    // avoiding null pointers on the deleted content before navigating in
    // `onComplete`
    setTimeout(() => {
      const deletedContent = data.mutateContent.deleteContent;

      const chapters = store
        .get(courseId)!
        .getLinkedRecord("chapters")
        ?.getLinkedRecords("elements");
      // `.getLinkedRecord("chapters")` rarely seems to return null for
      // some reason since this is the behavior we actually want to archive
      // here, I'm fine with it
      if (chapters)
        for (const chapter of chapters) {
          const contents = chapter.getLinkedRecords("contents")!;
          if (contents?.length === 0) continue;

          const newContents = contents.filter((content) => {
            const isNotDeleted = content.getDataID() !== deletedContent;
            if (!isNotDeleted) {
              store.delete(deletedContent);
              // FIXME: deletion of content isn't propagated to the "other
              // content" section, even though it should my guess is that
              // something's not handled the right way in the course lecturer
              // view
            }

            return isNotDeleted;
          });
          chapter.setLinkedRecords(newContents, "contents");
        }

      store.delete(data.mutateContent.deleteContent);
    }, 500);
  };
