import type { TutorWidgetQuery } from "@/__generated__/TutorWidgetQuery.graphql";
import logo from "@/assets/logo.svg";
import { isSwitchedOn } from "@/components/admin-settings/publicSettings";
import { getUnlockedItemAndEquiped } from "@/components/items/logic/GetItems";
import WidgetWrapper, {
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import { useAITutorStore } from "@/stores/aiTutorStore";
import { graphql, useLazyLoadQuery } from "react-relay";

/** The mascot, with a message about the recent work of the user. */
export default function TutorWidget({
  courseId,
  publicSettings,
  feedback,
}: WidgetProps) {
  const openChat = useAITutorStore((state) => state.openChat);
  const { inventoryForUser, tutorImmersiveWidgetSpeechContent: message } =
    useLazyLoadQuery<TutorWidgetQuery>(
      graphql`
        query TutorWidgetQuery($courseId: UUID!) {
          tutorImmersiveWidgetSpeechContent(courseId: $courseId)
          inventoryForUser {
            items {
              id
              itemId
              equipped
              unlocked
              unlockedTime
            }
          }
        }
      `,
      { courseId },
      { fetchPolicy: "network-only" },
    );
  const avatar = getUnlockedItemAndEquiped(inventoryForUser, "tutors")?.url;
  const canChat = isSwitchedOn(publicSettings, "ai.tutor.available");

  return (
    <WidgetWrapper
      title="Tutor"
      linkLabel="Ask the tutor"
      onButtonClick={canChat ? openChat : undefined}
      feedback={feedback}
    >
      <div className="flex min-h-full items-center gap-4">
        <img
          src={avatar ? decodeURIComponent(avatar) : logo}
          alt=""
          className="size-22 flex-none object-contain"
        />
        <p className="min-w-0 rounded-box rounded-bl-none bg-surface-muted p-3 wrap-anywhere">
          {message}
        </p>
      </div>
    </WidgetWrapper>
  );
}
