import type { Decorations } from "@/components/items/logic/GetItems";
import { useDecorations } from "@/components/items/useDecorations";
import ProfilePicAndBorder from "@/components/profile/header/common/ProfilePicAndBorder";
import { EmojiEvents } from "@mui/icons-material";
import { Link } from "@/src/navigation";
import { type CSSProperties, Fragment } from "react";
import type { RankedUser } from "./ranking";

const trophyClasses = ["text-warning-light", "text-fg-subtle", "text-warning"];

/** People with rank, picture and score; a tap opens their profile. */
export function LeaderboardRows({
  ranking,
  highlightUserId,
  currentUserId = highlightUserId,
  unit = "points",
  showsGaps = true,
}: {
  ranking: RankedUser[];
  highlightUserId: string;
  currentUserId?: string;
  unit?: string;
  /** Mark where people are left out. */
  showsGaps?: boolean;
}) {
  const decorations = useDecorations(
    ranking.flatMap(({ userId, isDeleted }) => (isDeleted ? [] : [userId])),
  );

  return (
    <ol className="m-0 flex list-none flex-col gap-1.5 p-0">
      {ranking.map((user, index) => {
        const isGap =
          showsGaps && index > 0 && user.index > ranking[index - 1].index + 1;
        return (
          <Fragment key={user.userId}>
            {isGap && (
              <li aria-hidden className="text-center text-fg-subtle">
                ···
              </li>
            )}
            <li>
              <Row
                user={user}
                unit={unit}
                decorations={decorations.get(user.userId)}
                isHighlighted={user.userId === highlightUserId}
                isCurrentUser={user.userId === currentUserId}
              />
            </li>
          </Fragment>
        );
      })}
    </ol>
  );
}

function Row({
  user: { rank, userId, name, isDeleted, score },
  unit,
  decorations,
  isHighlighted,
  isCurrentUser,
}: {
  user: RankedUser;
  unit: string;
  decorations?: Decorations;
  isHighlighted: boolean;
  isCurrentUser: boolean;
}) {
  const classes = `relative flex min-h-14 items-center gap-3 overflow-hidden rounded-box border py-1.5 pr-3 pl-4 ${
    isHighlighted ? "border-primary bg-primary-soft font-medium" : "border-line"
  }`;
  const content = (
    <>
      <span
        aria-hidden
        className="absolute inset-y-0 left-0 w-1.5 bg-cover"
        style={backgroundStyle(decorations)}
      />
      <span className="flex w-11 flex-none items-center gap-0.5 tabular-nums">
        {rank}
        {rank <= 3 && (
          <EmojiEvents
            aria-hidden
            className={trophyClasses[rank - 1]}
            sx={{ fontSize: 20 }}
          />
        )}
      </span>
      <ProfilePicAndBorder
        height={40}
        profilePic={decorations?.picture}
        profilePicFrame={decorations?.frame}
      />
      <span className="line-clamp-2 min-w-0 grow wrap-anywhere">
        {name}
        {isCurrentUser && " (you)"}
      </span>
      <span className="flex-none text-right text-sm tabular-nums">
        {score.toLocaleString("en")} {unit}
      </span>
    </>
  );

  if (isDeleted) {
    return <div className={`${classes} text-fg-muted`}>{content}</div>;
  }
  return (
    <Link
      href={isCurrentUser ? "/profile" : `/profile/${userId}`}
      className={`${classes} hover:bg-surface-hover`}
    >
      {content}
    </Link>
  );
}

function backgroundStyle(decorations?: Decorations): CSSProperties | undefined {
  const { url, backColor } = decorations?.background ?? {};
  if (url) return { backgroundImage: `url(${url})` };
  return backColor ? { backgroundColor: backColor } : undefined;
}
