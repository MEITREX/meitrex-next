import { EmptyState } from "@/components/ui/EmptyState";
import { ToggleOffOutlined } from "@mui/icons-material";
import { Button } from "@mui/material";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";
import { type FeatureName, useFeatures } from "./useFeatures";

/**
 * Around a page that belongs to one kind of gamification. Nothing links to it
 * while that is off, but old links and bookmarks still lead there.
 */
export function FeatureRoute({
  feature,
  courseId,
  children,
}: {
  feature: FeatureName;
  courseId?: string;
  children: ReactNode;
}) {
  const features = useFeatures(courseId);
  if (features[feature]) return children;

  return features.available && !features.gamification ? (
    <EmptyState
      title="You have switched gamification off"
      icon={<ToggleOffOutlined />}
      action={
        <Button component={Link} href="/settings/gamification">
          Open the settings
        </Button>
      }
    >
      Switch it on again to see this page.
    </EmptyState>
  ) : (
    <EmptyState
      title="This page is switched off"
      icon={<ToggleOffOutlined />}
      action={
        <Button component={Link} href="/">
          Go to the dashboard
        </Button>
      }
    >
      The administrators have switched this feature off.
    </EmptyState>
  );
}
