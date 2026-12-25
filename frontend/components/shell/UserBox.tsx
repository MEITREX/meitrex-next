import { WidgetApiItemInventoryForUserQuery } from "@/__generated__/WidgetApiItemInventoryForUserQuery.graphql";
import { useCurrency } from "@/app/contexts/CurrencyContext";
import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { getUnlockedItemAndEquiped } from "@/components/items/logic/GetItems";
import ProfilePicAndBorder from "@/components/profile/header/common/ProfilePicAndBorder";
import { widgetApiItemInventoryForUserQuery } from "@/components/widgets/api/WidgetApi";
import { PersonOutlined } from "@mui/icons-material";
import { LinearProgress } from "@mui/material";
import { Link } from "@/src/navigation";
import type { ReactNode } from "react";
import { useAuth } from "react-oidc-context";
import { useLazyLoadQuery } from "react-relay";
import { useLevelInfo } from "./useLevelInfo";

/** Name, picture and, with gamification, level and coins of the user. */
export function UserBox({
  userId,
  actions,
  onNavigate,
}: {
  userId: string;
  actions?: ReactNode;
  onNavigate?: () => void;
}) {
  const auth = useAuth();

  return (
    <div className="rounded-box bg-surface p-2.5">
      <div className="flex items-center gap-1">
        <Link
          href="/profile"
          onClick={onNavigate}
          className="flex min-h-tap min-w-0 grow items-center gap-1.5 rounded-control pl-1.5 font-medium hover:bg-surface-hover"
        >
          <GamificationGuard feature="items" fallback={<PersonOutlined />}>
            <ProfilePicture />
          </GamificationGuard>
          <span className="line-clamp-2 min-w-0 text-sm/5 wrap-anywhere">
            {auth.user?.profile.name ?? "Profile"}
          </span>
        </Link>
        {actions}
      </div>
      <div className="mt-2 border-t border-line px-2 pt-2 pb-1 text-sm empty:hidden">
        <GamificationGuard feature="xp">
          <Level userId={userId} />
        </GamificationGuard>
        <GamificationGuard feature="items">
          <CoinBalance onNavigate={onNavigate} />
        </GamificationGuard>
      </div>
    </div>
  );
}

function ProfilePicture() {
  const { inventoryForUser } =
    useLazyLoadQuery<WidgetApiItemInventoryForUserQuery>(
      widgetApiItemInventoryForUserQuery,
      {},
      { fetchPolicy: "store-or-network" },
    );
  const picture = getUnlockedItemAndEquiped(inventoryForUser, "profilePics");
  const frame = getUnlockedItemAndEquiped(inventoryForUser, "profilePicFrames");

  // Without an own picture an icon says more than an empty frame.
  if (!picture && !frame) return <PersonOutlined />;
  return (
    <span className="flex-none">
      <ProfilePicAndBorder
        height={36}
        profilePic={picture}
        profilePicFrame={frame}
      />
    </span>
  );
}

function Level({ userId }: { userId: string }) {
  const info = useLevelInfo(userId);
  if (!info) return null;

  const { level, xp, xpForLevel } = info;
  return (
    <>
      <div className="flex justify-between gap-2">
        <span className="font-medium">Level {level}</span>
        <span className="text-fg-muted">
          {xp} of {xpForLevel} XP
        </span>
      </div>
      <LinearProgress
        variant="determinate"
        aria-label="Progress to the next level"
        value={xpForLevel > 0 ? Math.min(100, (xp / xpForLevel) * 100) : 100}
        sx={{ mt: 0.5 }}
      />
    </>
  );
}

function CoinBalance({ onNavigate }: { onNavigate?: () => void }) {
  const { points } = useCurrency();
  return (
    <Link
      href="/items"
      onClick={onNavigate}
      className="mt-1 -ml-1 flex min-h-8 w-fit items-center gap-1.5 rounded-control px-1 text-fg-muted hover:bg-surface-hover max-wide:min-h-tap"
    >
      <img src="/lottery/coins.webp" alt="" width={18} height={18} />
      {(points ?? 0).toLocaleString("en")} coins
    </Link>
  );
}
