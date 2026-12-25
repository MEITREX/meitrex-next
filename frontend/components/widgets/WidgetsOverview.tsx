import type { GamificationCategory } from "@/__generated__/WidgetApiRecommendationFeedbackMutation.graphql";
import type { WidgetsOverviewQuery } from "@/__generated__/WidgetsOverviewQuery.graphql";
import { isSwitchedOn } from "@/components/admin-settings/publicSettings";
import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import {
  type Features,
  useFeatures,
} from "@/components/gamification-guard/useFeatures";
import WidgetSettings from "@/components/widgets/common/WidgetSettings";
import AchievementWidgetOverview from "@/components/widgets/components/achievement/AchievementWidgetOverview";
import ForumActivityWidget from "@/components/widgets/components/forum/ForumActivityWidget";
import ItemWidget from "@/components/widgets/components/item/ItemWidget";
import LeaderboardWidget from "@/components/widgets/components/leaderboard/LeaderboardWidget";
import LotteryWidget from "@/components/widgets/components/lottery/LotteryWidget";
import OpenQuestionWidget from "@/components/widgets/components/question/OpenQuestionWidget";
import TutorWidget from "@/components/widgets/components/tutor/TutorWidget";
import XPWidget from "@/components/widgets/components/xpsystem/XPWidget";
import { partition } from "lodash-es";
import { type ComponentType, Suspense, useState, useTransition } from "react";
import { ErrorBoundary } from "react-error-boundary";
import { graphql, useLazyLoadQuery } from "react-relay";
import WidgetFeedback from "./common/WidgetFeedback";
import type { WidgetProps } from "./common/WidgetWrapper";
import WidgetsSkeleton, { WidgetSkeleton } from "./Skeleton/WidgetSkeleton";

type Widget = {
  category: GamificationCategory;
  isOn: (features: Features, isSettingOn: (key: string) => boolean) => boolean;
  component: ComponentType<WidgetProps>;
};

/**
 * One widget for each category the server can recommend. Users without a
 * recommendation get the first ones.
 */
const widgets: Widget[] = [
  {
    category: "PROGRESSION",
    isOn: ({ xp }) => xp,
    component: XPWidget,
  },
  {
    category: "INCENTIVE",
    isOn: ({ achievements }) => achievements,
    component: AchievementWidgetOverview,
  },
  {
    category: "ASSISTANCE",
    isOn: (_, isSettingOn) => isSettingOn("media.forum.enabled"),
    component: ForumActivityWidget,
  },
  {
    category: "SOCIALIZATION",
    isOn: ({ leaderboards, leaderboardPeriods }) =>
      leaderboards && leaderboardPeriods.includes("WEEKLY"),
    component: LeaderboardWidget,
  },
  {
    category: "ALTRUISM",
    isOn: (_, isSettingOn) => isSettingOn("media.forum.enabled"),
    component: OpenQuestionWidget,
  },
  {
    category: "IMMERSION",
    isOn: ({ tutorWidget }) => tutorWidget,
    component: TutorWidget,
  },
  {
    category: "CUSTOMIZATION",
    isOn: ({ items }) => items,
    component: ItemWidget,
  },
  {
    category: "RISK_REWARD",
    isOn: ({ lottery }) => lottery,
    component: LotteryWidget,
  },
];

type Properties = {
  userId: string;
  courseId: string;
};

/** The gamification widgets of a course, chosen for the player type. */
export default function WidgetsOverview(props: Properties) {
  return (
    // The course must work without its widgets.
    <ErrorBoundary fallback={null}>
      <Suspense fallback={<WidgetsSkeleton />}>
        <GamificationGuard courseId={props.courseId}>
          <Widgets {...props} />
        </GamificationGuard>
      </Suspense>
    </ErrorBoundary>
  );
}

function Widgets({ userId, courseId }: Properties) {
  const features = useFeatures(courseId);
  const [fetchKey, setFetchKey] = useState(0);
  const [, startTransition] = useTransition();
  const { coursesByIds, currentUserWidgetSettings, publicSettings } =
    useLazyLoadQuery<WidgetsOverviewQuery>(
      graphql`
        query WidgetsOverviewQuery($courseId: UUID!) {
          coursesByIds(ids: [$courseId]) {
            id
            widgetRecommendations {
              category
              requestFeedback
            }
          }
          currentUserWidgetSettings {
            numberOfRecommendations
            recommendationRefreshInterval
          }
          publicSettings(courseId: $courseId) {
            key
            value
          }
        }
      `,
      { courseId },
      { fetchPolicy: "network-only", fetchKey },
    );

  const { numberOfRecommendations, recommendationRefreshInterval } =
    currentUserWidgetSettings;
  const recommendations = coursesByIds[0]?.widgetRecommendations ?? [];
  const available = widgets.filter(({ isOn }) =>
    isOn(features, (key) => isSwitchedOn(publicSettings, key)),
  );
  if (available.length === 0) return null;

  const isRecommended = ({ category }: Widget) =>
    recommendations.some((entry) => entry.category === category);
  // The server keeps its choice for some hours. If the user asks for more
  // widgets in the meantime, others fill the places.
  const shown = partition(available, isRecommended)
    .flat()
    .slice(0, numberOfRecommendations);

  return (
    <section aria-label="Widgets" className="mb-6">
      <div className="flex justify-end">
        <WidgetSettings
          refreshInterval={recommendationRefreshInterval}
          numWidgets={numberOfRecommendations}
          // Another number of widgets needs other recommendations.
          onSaved={() =>
            startTransition(() => setFetchKey((current) => current + 1))
          }
        />
      </div>
      {shown.length > 0 && (
        // Phones scroll sideways, so that the chapters stay in reach.
        <ul className="no-scrollbar -mx-(--mx-sheet-x) flex snap-x snap-mandatory scroll-px-(--mx-sheet-x) gap-3 overflow-x-auto px-(--mx-sheet-x) wide:mx-0 wide:grid lg:grid-cols-2 wide:gap-4 wide:overflow-visible wide:px-0">
          {shown.map(({ category, component: Component }) => (
            <li
              key={category}
              className="h-80 flex-none snap-start max-wide:w-[min(88%,380px)] max-wide:only:w-full wide:h-90"
            >
              <ErrorBoundary
                fallback={
                  <div className="flex h-full items-center justify-center rounded-card border border-line-strong p-4 text-fg-muted">
                    This widget could not be loaded.
                  </div>
                }
              >
                <Suspense fallback={<WidgetSkeleton />}>
                  <Component
                    userId={userId}
                    courseId={courseId}
                    publicSettings={publicSettings}
                    feedback={
                      recommendations.some(
                        (entry) =>
                          entry.category === category && entry.requestFeedback,
                      ) && <WidgetFeedback category={category} />
                    }
                  />
                </Suspense>
              </ErrorBoundary>
            </li>
          ))}
        </ul>
      )}
    </section>
  );
}
