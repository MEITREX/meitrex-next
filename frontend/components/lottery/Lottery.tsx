import type { LotteryApiLotteryRunMutation } from "@/__generated__/LotteryApiLotteryRunMutation.graphql";
import { useCurrency } from "@/app/contexts/CurrencyContext";
import { errorText, firstError } from "@/src/request";
import { useFeatures } from "@/components/gamification-guard/useFeatures";
import { refreshInventory } from "@/components/items/api/ItemsApi";
import { Coins } from "@/components/items/Coins";
import { findCatalogueItem } from "@/components/items/logic/GetItems";
import { type CatalogueItem, rarities } from "@/components/items/types/Types";
import { lotteryApiLotteryRunMutation } from "@/components/lottery/api/LotteryApi";
import { VolumeOff, VolumeUp } from "@mui/icons-material";
import { Alert, Button, IconButton } from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import { useMutation, useRelayEnvironment } from "react-relay";
import { Egg } from "./Egg";
import { Prize } from "./Prize";

type Draw = { item: CatalogueItem; soldFor?: number };

/** Buys an egg with a random item in it. Shows nothing while it is off. */
export default function Lottery({
  showsBalance = true,
}: {
  /** Not needed where the page says how many coins the user has. */
  showsBalance?: boolean;
}) {
  const { lottery, lotteryPrice } = useFeatures();
  return lottery ? (
    <Game price={lotteryPrice} showsBalance={showsBalance} />
  ) : null;
}

function Game({
  price,
  showsBalance,
}: {
  price: number;
  showsBalance: boolean;
}) {
  const environment = useRelayEnvironment();
  const { points } = useCurrency();
  const [isMuted, setMuted] = useState(false);
  const [draw, setDraw] = useState<Draw>();
  const [isOpen, setOpen] = useState(false);
  const [run, isRunning] = useMutation<LotteryApiLotteryRunMutation>(
    lotteryApiLotteryRunMutation,
  );

  const missing = points === null ? 0 : price - points;
  const isOpening = Boolean(draw) && !isOpen;

  function play(file: string) {
    if (isMuted) return;
    // Browsers may refuse to play sounds; the egg opens anyway.
    new Audio(`/sounds/${file}`).play().catch(() => {});
  }

  function openEgg() {
    run({
      variables: {},
      onError: (error) => void toast.error(errorText(error)),
      onCompleted({ lotteryRun }, errors) {
        refreshInventory(environment);
        const item = lotteryRun && findCatalogueItem(lotteryRun.id);
        if (!item) {
          toast.error(firstError(errors) ?? "This did not work.");
          return;
        }
        setOpen(false);
        setDraw({
          item,
          soldFor: lotteryRun.sold ? lotteryRun.sellCompensation : undefined,
        });
      },
    });
  }

  return (
    <div className="relative flex flex-col items-center gap-4 text-center">
      <div className="flex w-full items-center justify-between gap-2">
        <span className="font-medium">
          {showsBalance && points !== null && (
            <>
              You have <Coins amount={points} withWord />
            </>
          )}
        </span>
        <IconButton
          aria-label={isMuted ? "Turn sounds on" : "Turn sounds off"}
          onClick={() => setMuted(!isMuted)}
        >
          {isMuted ? <VolumeOff /> : <VolumeUp />}
        </IconButton>
      </div>

      {draw && isOpen ? (
        <Prize item={draw.item} soldFor={draw.soldFor} />
      ) : (
        <Egg
          isOpening={isOpening}
          onCrack={() => play("egg-crack.mp3")}
          onOpened={() => {
            setOpen(true);
            if (rarities.indexOf(draw!.item.rarity) >= rarities.indexOf("rare"))
              play("sparkle.mp3");
          }}
        />
      )}

      {missing > 0 && !isOpening && (
        <Alert severity="info" sx={{ width: "100%", textAlign: "left" }}>
          An egg costs <Coins amount={price} />. You need{" "}
          <Coins amount={missing} /> more.
        </Alert>
      )}
      <Button
        variant="contained"
        disabled={points === null || missing > 0 || isOpening}
        loading={isRunning}
        onClick={openEgg}
      >
        {isOpen ? "Open another egg for" : "Open an egg for"}&nbsp;
        <Coins amount={price} />
      </Button>
    </div>
  );
}
