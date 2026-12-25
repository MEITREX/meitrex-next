import { EmojiEventsOutlined } from "@mui/icons-material";
import { achievementImage } from "./achievementImage";

/** Picture of an achievement, pale until it is completed. */
export function AchievementPicture({
  name,
  completed,
  size,
}: {
  name: string;
  completed: boolean;
  size: number;
}) {
  const image = achievementImage(name);
  return (
    <span
      className={`flex max-w-full flex-none items-center justify-center overflow-hidden rounded-box bg-surface-muted text-fg-muted ${
        completed ? "" : "opacity-40 grayscale"
      }`}
      style={{ width: size, height: size }}
    >
      {image ? (
        <img
          src={image}
          alt=""
          width={size}
          height={size}
          loading="lazy"
          className="size-full object-cover"
        />
      ) : (
        <EmojiEventsOutlined sx={{ fontSize: size * 0.6 }} />
      )}
    </span>
  );
}
