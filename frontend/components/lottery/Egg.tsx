import { Box, keyframes } from "@mui/material";
import { useEffect, useEffectEvent, useState } from "react";

/** How long each picture of the opening egg is shown, in milliseconds. */
const frameTimes = [
  400, 400, 400, 400, 400, 150,
  // the egg cracks and falls apart
  50, 50, 50, 50, 50, 50,
];
/** The sound is two seconds long and has to end with the crack. */
const SOUND_FRAME = 1;
const CRACK_FRAME = 6;

const wobble = keyframes`
  0%, 100% { transform: rotate(0deg); }
  25%, 75% { transform: rotate(-5deg); }
  50% { transform: rotate(5deg); }
`;

const bounce = keyframes`
  0%, 100% { transform: rotate(0deg) translateY(0); }
  15% { transform: rotate(-5deg) translateY(-24px); }
  30% { transform: rotate(5deg) translateY(0); }
  45% { transform: rotate(-4deg) translateY(-16px); }
  60% { transform: rotate(4deg) translateY(0); }
  75% { transform: rotate(-12deg) translateY(-8px); }
  90% { transform: rotate(12deg) translateY(0); }
`;

/** An egg that wobbles until `isOpening` is set, and then cracks. */
export function Egg({
  isOpening,
  onCrack,
  onOpened,
}: {
  isOpening: boolean;
  /** Time to start the sound of the cracking egg. */
  onCrack: () => void;
  onOpened: () => void;
}) {
  const [frame, setFrame] = useState(0);
  const handleCrack = useEffectEvent(onCrack);
  const handleOpened = useEffectEvent(onOpened);

  useEffect(() => {
    if (!isOpening) return;
    if (matchMedia("(prefers-reduced-motion: reduce)").matches) {
      handleOpened();
      return;
    }
    const timer = setTimeout(() => {
      const next = frame + 1;
      if (next === SOUND_FRAME) handleCrack();
      if (next < frameTimes.length) setFrame(next);
      else handleOpened();
    }, frameTimes[frame]);
    return () => clearTimeout(timer);
  }, [isOpening, frame]);

  return (
    <Box
      aria-hidden
      sx={{
        position: "relative",
        width: 220,
        maxWidth: "100%",
        height: 180,
        transformOrigin: "bottom center",
        animation: !isOpening
          ? `${wobble} 1.2s ease-in-out infinite`
          : frame < CRACK_FRAME
            ? `${bounce} 0.6s ease-in-out infinite`
            : "none",
        "@media (prefers-reduced-motion: reduce)": { animation: "none" },
      }}
    >
      {/* All pictures are there from the start, so that none has to load
          in the middle of the animation. The egg stands at the left of them,
          because the upper half falls to the right. */}
      {frameTimes.map((_, index) => (
        <img
          key={index}
          src={`/lottery/egg-${index + 1}.webp`}
          alt=""
          width={330}
          height={298}
          className={`absolute inset-0 size-full translate-x-[19%] object-contain ${
            index === frame ? "" : "invisible"
          }`}
        />
      ))}
    </Box>
  );
}
