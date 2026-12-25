import { graphql } from "react-relay";

export const widgetApiItemInventoryForUserQuery = graphql`
  query WidgetApiItemInventoryForUserQuery {
    inventoryForUser {
      items {
        equipped
        id
        itemId
        unlocked
        unlockedTime
      }
    }
  }
`;

export const widgetApiSettingsMutation = graphql`
  mutation WidgetApiSettingsMutation(
    $widgetSettingsInput: WidgetSettingsInput!
  ) {
    setCurrentUserWidgetSettings(settings: $widgetSettingsInput) {
      numberOfRecommendations
      recommendationRefreshInterval
    }
  }
`;

export const widgetApiRecommendationFeedbackMutation = graphql`
  mutation WidgetApiRecommendationFeedbackMutation(
    $category: GamificationCategory!
    $feedback: RecommendationUserFeedback!
  ) {
    sendRecommendationFeedback(category: $category, feedback: $feedback)
  }
`;
