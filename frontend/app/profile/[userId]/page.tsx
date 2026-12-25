import type { ForumApiOtherUserForumActivityQuery } from "@/__generated__/ForumApiOtherUserForumActivityQuery.graphql";
import type { pagePublicProfileLevelQuery } from "@/__generated__/pagePublicProfileLevelQuery.graphql";
import type { pagePublicProfileQuery } from "@/__generated__/pagePublicProfileQuery.graphql";
import { forumApiOtherUserForumActivityQuery } from "@/components/forum/api/ForumApi";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { PublicCollection } from "@/components/items/PublicCollection";
import { useDecorations } from "@/components/items/useDecorations";
import { LeaderboardPositions } from "@/components/leaderboard/LeaderboardPositions";
import { AchievementOverview } from "@/components/profile/achievements/AchievementOverview";
import { ForumActivityList } from "@/components/profile/ForumActivityList";
import { ProfileBanner } from "@/components/profile/header/ProfileBanner";
import { LevelBar } from "@/components/profile/LevelBar";
import { EmptyState } from "@/components/ui/EmptyState";
import { LoadingState } from "@/components/ui/LoadingState";
import { PageHeader } from "@/components/ui/PageHeader";
import { DELETED_USER_ID } from "@/src/deletedUser";
import { publicName } from "@/src/publicName";
import { isUUID } from "@/src/utils";
import { PersonOffOutlined } from "@mui/icons-material";
import { Tab, Tabs } from "@mui/material";
import { useParams } from "@/src/navigation";
import { Suspense, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

export default function PublicProfilePage() {
  const { userId } = useParams<{ userId: string }>();
  return isUUID(userId) && userId !== DELETED_USER_ID ? (
    <PublicProfile userId={userId} />
  ) : (
    <UnknownUser />
  );
}

function UnknownUser() {
  return (
    <main>
      <PageHeader title="Profile" back />
      <EmptyState title="User not found" icon={<PersonOffOutlined />}>
        This account does not exist, or not any more.
      </EmptyState>
    </main>
  );
}

/** Level, items and achievements only show between people who share a course. */
function PublicProfile({ userId }: { userId: string }) {
  const { findPublicUserInfos } = useLazyLoadQuery<pagePublicProfileQuery>(
    graphql`
      query pagePublicProfileQuery($ids: [UUID!]!) {
        findPublicUserInfos(ids: $ids) {
          id
          userName
          nickname
        }
      }
    `,
    { ids: [userId] },
  );
  const features = useFeatures();
  const decorations = useDecorations([userId]);
  const [selectedTab, setSelectedTab] = useState("forum");

  const user = findPublicUserInfos[0];
  if (!user) return <UnknownUser />;
  const name = publicName(user);

  const tabs = [
    {
      id: "forum",
      label: "Forum",
      content: <ForumActivity userId={userId} />,
    },
    features.achievements && {
      id: "achievements",
      label: "Achievements",
      content: <AchievementOverview userId={userId} isOwn={false} />,
    },
    features.leaderboards && {
      id: "leaderboards",
      label: "Leaderboards",
      content: <LeaderboardPositions userId={userId} />,
    },
    features.items && {
      id: "items",
      label: "Items",
      content: <PublicCollection userId={userId} />,
    },
  ].filter((tab) => tab !== false);
  const activeTab = tabs.find(({ id }) => id === selectedTab) ?? tabs[0];

  return (
    <main>
      <PageHeader title="Profile" back />
      <ProfileBanner
        name={name}
        decorations={
          features.items ? (decorations.get(userId) ?? {}) : undefined
        }
      >
        {features.xp && (
          <Suspense fallback={null}>
            <PublicLevel userId={userId} />
          </Suspense>
        )}
      </ProfileBanner>
      {tabs.length === 1 ? (
        <h2 className="mt-6 text-[19px]/6 font-medium">Forum activity</h2>
      ) : (
        <Tabs
          value={activeTab.id}
          onChange={(_, id: string) => setSelectedTab(id)}
          variant="scrollable"
          aria-label="Profile"
        >
          {tabs.map(({ id, label }) => (
            <Tab key={id} value={id} label={label} />
          ))}
        </Tabs>
      )}
      <div className="pt-5">
        <Suspense key={activeTab.id} fallback={<LoadingState />}>
          {activeTab.content}
        </Suspense>
      </div>
    </main>
  );
}

function PublicLevel({ userId }: { userId: string }) {
  const { getUser } = useLazyLoadQuery<pagePublicProfileLevelQuery>(
    graphql`
      query pagePublicProfileLevelQuery($userId: ID!) {
        getUser(userID: $userId) {
          id
          xpValue
          requiredXP
          exceedingXP
          level
        }
      }
    `,
    { userId },
    { fetchPolicy: "store-and-network" },
  );
  const user = getUser?.[0];
  // Users who have opted out of gamification have no points, and those without a
  // common course get no answer.
  if (!user || user.xpValue === 0) return null;

  const xp = Math.round(user.exceedingXP);
  return (
    <LevelBar
      level={user.level}
      xp={xp}
      xpForLevel={xp + Math.round(user.requiredXP)}
    />
  );
}

function ForumActivity({ userId }: { userId: string }) {
  const { otherUserForumActivityByUserId } =
    useLazyLoadQuery<ForumApiOtherUserForumActivityQuery>(
      forumApiOtherUserForumActivityQuery,
      { id: userId },
      { fetchPolicy: "store-and-network" },
    );
  return (
    <ForumActivityList
      entries={otherUserForumActivityByUserId}
      hint="Only posts in forums of courses you share are shown."
    />
  );
}
