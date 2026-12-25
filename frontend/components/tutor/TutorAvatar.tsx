import { WidgetApiItemInventoryForUserQuery } from "@/__generated__/WidgetApiItemInventoryForUserQuery.graphql";
import logo from "@/assets/logo.svg";
import { getUnlockedItemAndEquiped } from "@/components/items/logic/GetItems";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { widgetApiItemInventoryForUserQuery } from "@/components/widgets/api/WidgetApi";
import { useLazyLoadQuery } from "react-relay";

/** The tutor avatar the user has equipped, or the logo. */
export default function TutorAvatar() {
  const { items } = useFeatures();
  return items ? <EquippedAvatar /> : <Avatar src={logo} />;
}

function EquippedAvatar() {
  const { inventoryForUser } =
    useLazyLoadQuery<WidgetApiItemInventoryForUserQuery>(
      widgetApiItemInventoryForUserQuery,
      {},
      { fetchPolicy: "store-or-network" },
    );
  const equipped = getUnlockedItemAndEquiped(inventoryForUser, "tutors");
  return <Avatar src={equipped?.url ?? logo} />;
}

function Avatar({ src }: { src: string }) {
  return (
    <span className="block size-11 flex-none overflow-hidden rounded-full border border-line-strong bg-white">
      <img src={src} alt="" className="size-full object-contain p-1" />
    </span>
  );
}
