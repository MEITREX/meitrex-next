import type {
  GamificationCategory,
  RecommendationUserFeedback,
  WidgetApiRecommendationFeedbackMutation,
} from "@/__generated__/WidgetApiRecommendationFeedbackMutation.graphql";
import { widgetApiRecommendationFeedbackMutation } from "@/components/widgets/api/WidgetApi";
import {
  Close,
  SentimentSatisfied,
  SentimentVeryDissatisfied,
  SentimentVerySatisfied,
} from "@mui/icons-material";
import { Button, IconButton } from "@mui/material";
import { type ReactNode, useState } from "react";
import { useMutation } from "react-relay";

const answers: {
  feedback: RecommendationUserFeedback;
  label: string;
  icon: ReactNode;
}[] = [
  {
    feedback: "LESS_OFTEN",
    label: "Less often",
    icon: <SentimentVeryDissatisfied color="error" />,
  },
  {
    feedback: "JUST_RIGHT",
    label: "Just right",
    icon: <SentimentSatisfied color="warning" />,
  },
  {
    feedback: "MORE_OFTEN",
    label: "More often",
    icon: <SentimentVerySatisfied color="success" />,
  },
];

/** Lets users tell the recommendation how often they want a widget. */
export default function WidgetFeedback({
  category,
}: {
  category: GamificationCategory;
}) {
  const [isOpen, setOpen] = useState(true);
  const [hasFailed, setFailed] = useState(false);
  const [sendFeedback, isSending] =
    useMutation<WidgetApiRecommendationFeedbackMutation>(
      widgetApiRecommendationFeedbackMutation,
    );

  if (!isOpen) return null;

  return (
    <div className="mx-2 mb-2 flex-none rounded-control bg-surface-muted p-2">
      <div className="flex items-center justify-between gap-2 pl-1 text-sm">
        How often do you want to see this widget?
        <IconButton
          size="small"
          aria-label="Do not answer"
          onClick={() => setOpen(false)}
        >
          <Close fontSize="small" />
        </IconButton>
      </div>
      <div className="grid grid-cols-3 gap-1">
        {answers.map(({ feedback, label, icon }) => (
          <Button
            key={feedback}
            size="small"
            color="inherit"
            disabled={isSending}
            onClick={() =>
              sendFeedback({
                variables: { category, feedback },
                onCompleted: () => setOpen(false),
                onError: () => setFailed(true),
              })
            }
            sx={{ flexDirection: "column", px: 0.5, fontSize: "0.8125rem" }}
          >
            {icon}
            {label}
          </Button>
        ))}
      </div>
      {hasFailed && (
        <p role="alert" className="px-1 text-sm text-error">
          Your answer could not be saved. Try again later.
        </p>
      )}
    </div>
  );
}
