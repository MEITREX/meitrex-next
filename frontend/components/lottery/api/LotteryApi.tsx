import { graphql } from "react-relay";

export const lotteryApiLotteryRunMutation = graphql`
  mutation LotteryApiLotteryRunMutation {
    lotteryRun {
      id
      sold
      sellCompensation
    }
  }
`;

export const lotteryApiLotteryEquipItemMutation = graphql`
  mutation LotteryApiLotteryEquipItemMutation($itemId: UUID!) {
    equipItem(itemId: $itemId) {
      userId
      items {
        id
        itemId
        equipped
      }
    }
  }
`;
