import type { ItemsApiInventoryForUserQuery } from "@/__generated__/ItemsApiInventoryForUserQuery.graphql";
import type { layoutOwnProfileQuery } from "@/__generated__/layoutOwnProfileQuery.graphql";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { inventoryForUserQuery } from "@/components/items/api/ItemsApi";
import {
  equippedDecorations,
  getItemsMerged,
} from "@/components/items/logic/GetItems";
import { ProfileBanner } from "@/components/profile/header/ProfileBanner";
import { LevelBar } from "@/components/profile/LevelBar";
import { useLevelInfo } from "@/components/shell/useLevelInfo";
import { LoadingState } from "@/components/ui/LoadingState";
import { NavTabs } from "@/components/ui/NavTabs";
import { PageHeader } from "@/components/ui/PageHeader";
import { type ComponentProps, type ReactNode, Suspense } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function OwnProfileLayout({
  children,
}: {
  children: ReactNode;
}) {
  const { currentUserInfo } = useLazyLoadQuery<layoutOwnProfileQuery>(
    graphql`
      query layoutOwnProfileQuery {
        currentUserInfo {
          id
          userName
          nickname
        }
      }
    `,
    {},
  );
  const { id, userName, nickname } = currentUserInfo;
  const { achievements, leaderboards, items, xp } = useFeatures();
  const Banner = items ? DecoratedBanner : ProfileBanner;

  return (
    <main>
      <PageHeader inLayout title="Profile" />
      <Banner name={nickname || userName} userName={userName}>
        {xp && <OwnLevel userId={id} />}
      </Banner>
      <NavTabs
        label="Profile"
        tabs={[
          { label: "General", href: "/profile/general" },
          { label: "Forum", href: "/profile/forum" },
          ...(achievements
            ? [{ label: "Achievements", href: "/profile/achievements" }]
            : []),
          ...(leaderboards
            ? [{ label: "Leaderboards", href: "/profile/leaderboard" }]
            : []),
        ]}
      />
      <div className="pt-5">
        <Suspense fallback={<LoadingState />}>{children}</Suspense>
      </div>
    </main>
  );
}

function DecoratedBanner(
  props: Omit<ComponentProps<typeof ProfileBanner>, "decorations">,
) {
  const { inventoryForUser } = useLazyLoadQuery<ItemsApiInventoryForUserQuery>(
    inventoryForUserQuery,
    {},
  );
  return (
    <ProfileBanner
      {...props}
      decorations={equippedDecorations(getItemsMerged(inventoryForUser))}
    />
  );
}

function OwnLevel({ userId }: { userId: string }) {
  const info = useLevelInfo(userId);
  return info ? <LevelBar {...info} /> : null;
}
