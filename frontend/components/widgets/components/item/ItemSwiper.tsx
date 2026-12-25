import type { WidgetApiItemInventoryForUserQuery } from "@/__generated__/WidgetApiItemInventoryForUserQuery.graphql";
import { getUnlockedItemsAndNotEquiped } from "@/components/items/logic/GetItems";
import { widgetApiItemInventoryForUserQuery } from "@/components/widgets/api/WidgetApi";
import { WidgetMessage } from "@/components/widgets/common/WidgetWrapper";
import Item from "@/components/widgets/components/item/Item";
import { useMemo } from "react";
import { useLazyLoadQuery } from "react-relay";
import "swiper/css";
import "swiper/css/navigation";
import { Autoplay, Navigation } from "swiper/modules";
import { Swiper, SwiperSlide } from "swiper/react";

/** The items a user owns but does not wear, one after the other. */
export default function ItemSwiper() {
  const { inventoryForUser } =
    useLazyLoadQuery<WidgetApiItemInventoryForUserQuery>(
      widgetApiItemInventoryForUserQuery,
      {},
      { fetchPolicy: "network-only" },
    );
  const items = useMemo(
    () => getUnlockedItemsAndNotEquiped(inventoryForUser),
    [inventoryForUser],
  );

  if (items.length === 0) {
    return (
      <WidgetMessage>
        Items you buy or win appear here until you wear them.
      </WidgetMessage>
    );
  }

  return (
    <Swiper
      modules={[Navigation, Autoplay]}
      navigation
      loop={items.length > 1}
      autoplay={
        window.matchMedia("(prefers-reduced-motion: reduce)").matches
          ? false
          : { delay: 5000, pauseOnMouseEnter: true, disableOnInteraction: true }
      }
      speed={800}
      className="h-full"
    >
      {items.map((item) => (
        <SwiperSlide key={item.id}>
          <Item item={item} />
        </SwiperSlide>
      ))}
    </Swiper>
  );
}
