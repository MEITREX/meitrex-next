import WidgetWrapper, {
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";
import ItemSwiper from "./ItemSwiper";

export default function ItemWidget({ feedback }: WidgetProps) {
  return (
    <WidgetWrapper
      title="Items"
      linkHref="/items"
      linkLabel="Show all"
      feedback={feedback}
    >
      <ItemSwiper />
    </WidgetWrapper>
  );
}
