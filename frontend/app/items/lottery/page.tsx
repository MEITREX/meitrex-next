import { FeatureRoute } from "@/components/gamification-guard/FeatureRoute";
import Lottery from "@/components/lottery/Lottery";
import { Card } from "@/components/ui/Card";

export default function LotteryPage() {
  return (
    <FeatureRoute feature="lottery">
      <Card className="mx-auto max-w-xl">
        <Lottery showsBalance={false} />
      </Card>
    </FeatureRoute>
  );
}
