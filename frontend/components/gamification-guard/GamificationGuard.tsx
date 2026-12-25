import type { ReactNode } from "react";
import { type FeatureName, useFeatures } from "./useFeatures";

/**
 * Shows its children only while the given kind of gamification is on for the
 * user, by default any gamification. Pass the course id on course pages.
 */
export default function GamificationGuard({
  feature = "gamification",
  courseId,
  fallback = null,
  children,
}: {
  feature?: FeatureName;
  courseId?: string;
  /** Shown instead of the children when it is switched off. */
  fallback?: ReactNode;
  children: ReactNode;
}) {
  return useFeatures(courseId)[feature] ? children : fallback;
}
