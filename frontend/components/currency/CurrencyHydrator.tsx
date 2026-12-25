import type { ItemsApiInventoryForUserQuery } from "@/__generated__/ItemsApiInventoryForUserQuery.graphql";
import { useCurrency } from "@/app/contexts/CurrencyContext";
import GamificationGuard from "@/components/gamification-guard/GamificationGuard";
import { inventoryForUserQuery } from "@/components/items/api/ItemsApi";
import { useEffect } from "react";
import { useLazyLoadQuery } from "react-relay";

/** Keeps the coins in the currency context equal to those in the Relay store. */
export default function CurrencyHydrator() {
  return (
    <GamificationGuard feature="items">
      <Hydrator />
    </GamificationGuard>
  );
}

function Hydrator() {
  const { setPoints } = useCurrency();
  const { inventoryForUser } = useLazyLoadQuery<ItemsApiInventoryForUserQuery>(
    inventoryForUserQuery,
    {},
    { fetchPolicy: "store-or-network" },
  );

  useEffect(() => {
    setPoints(inventoryForUser.unspentPoints);
  }, [inventoryForUser.unspentPoints, setPoints]);

  return null;
}
