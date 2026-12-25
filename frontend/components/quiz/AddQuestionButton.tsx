import { AppDialog } from "@/components/ui/AppDialog";
import {
  Add,
  CompareArrows,
  Numbers,
  RateReviewOutlined,
  RuleOutlined,
  ShortTextOutlined,
  SpaceBarOutlined,
  type SvgIconComponent,
} from "@mui/icons-material";
import {
  Button,
  List,
  ListItemButton,
  ListItemIcon,
  ListItemText,
} from "@mui/material";
import { useState } from "react";
import { QUESTION_KIND_LABELS, type QuestionKind } from "./questionData";

const KINDS: [QuestionKind, SvgIconComponent, string][] = [
  ["MULTIPLE_CHOICE", RuleOutlined, "Tick all right answers"],
  ["CLOZE", SpaceBarOutlined, "Fill the blanks in a text"],
  ["ASSOCIATION", CompareArrows, "Find what belongs together"],
  ["EXACT_ANSWER", ShortTextOutlined, "Type a word or a short text"],
  ["NUMERIC", Numbers, "Enter a number, within a tolerance"],
  [
    "SELF_ASSESSMENT",
    RateReviewOutlined,
    "Answer freely and compare with a sample solution",
  ],
];

/** Button and dialog to choose the type of a new question. */
export function AddQuestionButton({
  onChoose,
}: {
  onChoose: (kind: QuestionKind) => void;
}) {
  const [isOpen, setOpen] = useState(false);

  return (
    <>
      <Button
        variant="contained"
        startIcon={<Add />}
        onClick={() => setOpen(true)}
      >
        Add question
      </Button>
      <AppDialog
        open={isOpen}
        title="Type of the question"
        size="xs"
        onClose={() => setOpen(false)}
      >
        <List disablePadding sx={{ mx: -2 }}>
          {KINDS.map(([kind, Icon, description]) => (
            <ListItemButton
              key={kind}
              onClick={() => {
                setOpen(false);
                onChoose(kind);
              }}
            >
              <ListItemIcon>
                <Icon />
              </ListItemIcon>
              <ListItemText
                primary={QUESTION_KIND_LABELS[kind]}
                secondary={description}
              />
            </ListItemButton>
          ))}
        </List>
      </AppDialog>
    </>
  );
}
