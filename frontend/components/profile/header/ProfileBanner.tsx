import type { Decorations } from "@/components/items/logic/GetItems";
import type { ReactNode } from "react";
import ProfilePicAndBorder from "./common/ProfilePicAndBorder";

/** Name of a user with everything they have equipped. */
export function ProfileBanner({
  name,
  userName,
  decorations,
  children,
}: {
  name: string;
  userName?: string;
  /** Leave out while items are switched off. */
  decorations?: Decorations;
  /** Shown next to the picture, for example the level. */
  children?: ReactNode;
}) {
  const { background, tutor } = decorations ?? {};

  return (
    <section className="mb-4 overflow-hidden rounded-card border border-line-strong">
      {decorations && (
        <div
          className="relative h-24 bg-surface-muted bg-cover bg-center sm:h-32"
          style={{
            backgroundColor: background?.backColor ?? undefined,
            backgroundImage: background?.url
              ? `url(${background.url})`
              : undefined,
          }}
        >
          {tutor?.url && (
            <img
              src={tutor.url}
              alt=""
              width={80}
              height={80}
              className="absolute right-3 bottom-2 size-16 rounded-box bg-surface object-contain p-1 sm:size-20"
            />
          )}
        </div>
      )}
      <div
        className={`flex gap-3 p-4 sm:gap-4 ${decorations || children ? "items-start" : "items-center"}`}
      >
        <div
          className={`relative flex-none rounded-box bg-surface ${decorations ? "-mt-12 p-1" : ""}`}
        >
          <ProfilePicAndBorder
            height={decorations ? 84 : 56}
            profilePic={decorations?.picture}
            profilePicFrame={decorations?.frame}
          />
        </div>
        <div className="min-w-0 grow">
          <h2 className="text-[19px]/6 font-medium wrap-anywhere">{name}</h2>
          {userName && userName !== name && (
            <p className="text-sm text-fg-muted wrap-anywhere">{userName}</p>
          )}
          {children}
        </div>
      </div>
    </section>
  );
}
