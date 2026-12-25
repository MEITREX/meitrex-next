import { HoverCard } from "@/components/HoverCard";
import ProfilePicAndBorder from "@/components/profile/header/common/ProfilePicAndBorder";
import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { DELETED_USER_ID, DELETED_USER_NAME } from "@/src/deletedUser";
import { Link } from "@/src/navigation";
import { useContext } from "react";
import { useForumUser } from "../useForum";
import { type AuthorRef, AuthorsContext } from "./AuthorsProvider";
import { StaffRole } from "./StaffRole";

/** Name of an author as plain text. */
export function useAuthorName({ id, anonymous }: AuthorRef) {
  const { names, numbers } = useContext(AuthorsContext);
  const user = useForumUser();
  const isSelf = id === user.id;
  if (id === DELETED_USER_ID) return DELETED_USER_NAME;
  if (anonymous) {
    if (isSelf) return "You (anonymous)";
    const number = numbers.get(id);
    return number ? `Anonymous ${number}` : "Anonymous";
  }
  const name = names.get(id);
  if (name === undefined) return "…";
  if (name === null) return DELETED_USER_NAME;
  return isSelf ? `${name} (you)` : name;
}

/** Name of an author with a link to the profile, the role, and the picture. */
export function Author({
  author,
  hasPicture = false,
}: {
  author: AuthorRef;
  hasPicture?: boolean;
}) {
  const { names, decorations, roles } = useContext(AuthorsContext);
  const user = useForumUser();
  const name = useAuthorName(author);
  const { id, anonymous } = author;

  const plainName = names.get(id);
  if (anonymous || !plainName) {
    return <span className="text-fg-muted">{name}</span>;
  }

  const { picture, frame, background } = decorations.get(id) ?? {};
  const link = (
    <Link
      href={id === user.id ? "/profile" : `/profile/${id}`}
      className="flex min-w-0 items-center gap-2 font-medium hover:underline max-wide:min-h-tap"
    >
      {hasPicture && (
        <GamificationGuard feature="items">
          <ProfilePicAndBorder
            height={28}
            profilePic={picture}
            profilePicFrame={frame}
          />
        </GamificationGuard>
      )}
      <span className="min-w-0 wrap-anywhere">{name}</span>
    </Link>
  );

  // Without a picture there would be nothing to see on the card.
  const card = picture?.url ? (
    <HoverCard
      nickname={plainName}
      background={background?.url ?? background?.backColor ?? null}
      patternThemeBool={!!background?.url}
      foreground={background?.foreColor ?? "inherit"}
      profilePic={picture.url}
      frameBool={!!frame?.url}
      frame={frame?.url}
    >
      {link}
    </HoverCard>
  ) : (
    link
  );
  return (
    <span className="flex min-w-0 items-center gap-1.5">
      {card}
      <StaffRole role={roles.get(id)} />
    </span>
  );
}
