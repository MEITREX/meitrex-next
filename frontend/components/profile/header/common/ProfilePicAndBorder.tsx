import type { CatalogueItem } from "@/components/items/types/Types";
import { PersonOutlined } from "@mui/icons-material";

/** Square picture of a user with the frame around it. */
export default function ProfilePicAndBorder({
  profilePicFrame,
  profilePic,
  height,
}: {
  height: number;
  profilePicFrame: CatalogueItem | undefined;
  profilePic: CatalogueItem | undefined;
}) {
  return (
    <span
      className="relative block flex-none overflow-hidden rounded-box"
      style={{ width: height, height }}
    >
      <span
        className={`absolute flex items-center justify-center overflow-hidden rounded-control bg-surface-muted text-fg-muted ${
          profilePicFrame?.url ? "inset-[10%]" : "inset-0"
        }`}
      >
        {profilePic?.url ? (
          <img
            src={profilePic.url}
            alt=""
            width={height}
            height={height}
            loading="lazy"
            className="size-full object-cover"
          />
        ) : (
          <PersonOutlined sx={{ fontSize: height * 0.6 }} />
        )}
      </span>
      {profilePicFrame?.url && (
        <img
          src={profilePicFrame.url}
          alt=""
          width={height}
          height={height}
          loading="lazy"
          className="absolute inset-0 size-full object-cover"
        />
      )}
    </span>
  );
}
