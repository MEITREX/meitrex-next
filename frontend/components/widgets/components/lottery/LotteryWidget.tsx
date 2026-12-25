import Lottery from "@/components/lottery/Lottery";
import WidgetWrapper, {
  type WidgetProps,
} from "@/components/widgets/common/WidgetWrapper";

export default function LotteryWidget({ feedback }: WidgetProps) {
  return (
    <WidgetWrapper
      title="Lottery"
      linkHref="/items/lottery"
      linkLabel="Open"
      feedback={feedback}
    >
      <Lottery />
    </WidgetWrapper>
  );
}
