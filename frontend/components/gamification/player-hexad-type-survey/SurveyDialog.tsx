import type { SurveyDialogEvaluateMutation } from "@/__generated__/SurveyDialogEvaluateMutation.graphql";
import { errorText, firstError } from "@/src/request";
import { NicknameField } from "@/components/settings/NicknameField";
import { randomNickname } from "@/components/settings/randomNickname";
import { useSetNickname } from "@/components/settings/useSetNickname";
import { AppDialog } from "@/components/ui/AppDialog";
import { useConfirmation } from "@/src/useConfirmation";
import { Alert, Button, LinearProgress, Link } from "@mui/material";
import { useEffect, useRef, useState } from "react";
import { graphql, useMutation } from "react-relay";
import { AgreementScale } from "./AgreementScale";
import { shuffledStatements } from "./statements";
import { RESULT_EXPLANATION, type Score, SurveyResult } from "./SurveyResult";

type Step = "nickname" | "start" | "statements" | "completed" | "skipped";

const STATEMENTS_PER_PAGE = 4;

/** How much the user agrees, from 1 to 7, by the id of the statement. */
type Answers = Record<string, number>;

/**
 * The survey about player types, optionally with a step for the nickname. The
 * survey that comes by itself can be skipped, which the server remembers. One
 * that users open themselves is only cancelled, and nothing changes.
 */
export function SurveyDialog({
  userId,
  asksForNickname = false,
  isVoluntary = false,
  isRepeat = false,
  onClose,
}: {
  userId: string;
  asksForNickname?: boolean;
  isVoluntary?: boolean;
  /** There is a result already, which the new answers replace. */
  isRepeat?: boolean;
  onClose: () => void;
}) {
  const [step, setStep] = useState<Step>(
    asksForNickname ? "nickname" : "start",
  );
  const [error, setError] = useState<string>();

  const [newNickname, setNewNickname] = useState(randomNickname);
  const [saveNickname, isSavingNickname] = useSetNickname();

  const confirm = useConfirmation();
  const [statements] = useState(shuffledStatements);
  const [page, setPage] = useState(0);
  const [answers, setAnswers] = useState<Answers>({});
  /** Set by an attempt to go on, so that nobody is warned too early. */
  const [showsMissing, setShowsMissing] = useState(false);
  const [scores, setScores] = useState<readonly Score[]>([]);
  const pageRef = useRef<HTMLDivElement>(null);
  const [evaluate, isSending] = useMutation<SurveyDialogEvaluateMutation>(
    graphql`
      mutation SurveyDialogEvaluateMutation(
        $userId: UUID!
        $input: PlayerAnswerInput!
      ) {
        evaluatePlayerHexadScore(userId: $userId, input: $input) {
          defaultInput
          scores {
            type
            value
          }
        }
      }
    `,
  );

  // A new page starts at the top, for the eyes and for the keyboard.
  useEffect(() => {
    pageRef.current?.scrollIntoView({ block: "start" });
    pageRef.current?.focus({ preventScroll: true });
  }, [step, page]);

  function goTo(newStep: Step) {
    setError(undefined);
    setStep(newStep);
  }

  function continueWithNickname() {
    saveNickname({
      variables: { nickname: newNickname.trim() },
      onError: (error) => setError(errorText(error)),
      onCompleted: () => goTo("start"),
    });
  }

  /** Without any answers the server counts the survey as skipped. */
  function send(isSkipped: boolean) {
    const given = isSkipped
      ? []
      : statements.map(({ id }) => ({ statement: id, agreement: answers[id] }));
    evaluate({
      variables: { userId, input: { answers: given } },
      updater(store) {
        const score = store.getRootField("evaluatePlayerHexadScore");
        if (!score) return;
        store
          .getRoot()
          .setLinkedRecord(score, "getPlayerHexadScoreById", { userId });
      },
      onError: (error) => setError(errorText(error)),
      onCompleted({ evaluatePlayerHexadScore }, errors) {
        const text = firstError(errors);
        if (text) return setError(text);
        setScores(evaluatePlayerHexadScore.scores);
        goTo(isSkipped ? "skipped" : "completed");
      },
    });
  }

  const pageCount = Math.ceil(statements.length / STATEMENTS_PER_PAGE);
  const isLastPage = page === pageCount - 1;
  const shown = statements.slice(
    page * STATEMENTS_PER_PAGE,
    (page + 1) * STATEMENTS_PER_PAGE,
  );
  const answeredCount = Object.keys(answers).length;

  function turnTo(newPage: number) {
    setError(undefined);
    setShowsMissing(false);
    setPage(newPage);
  }

  function next() {
    const missing = shown.findIndex(({ id }) => !(id in answers));
    if (missing >= 0) {
      setShowsMissing(true);
      pageRef.current
        ?.querySelectorAll("fieldset")
        [missing].querySelector("input")
        ?.focus();
    } else if (isLastPage) {
      send(false);
    } else {
      turnTo(page + 1);
    }
  }

  const isDone = step === "completed" || step === "skipped";
  const skipAll = () => send(true);
  async function close() {
    if (isSending) return;
    // After an error the user must be able to leave as well.
    if (isDone || error) return onClose();
    const mayDiscard =
      answeredCount === 0 ||
      (await confirm({
        title: isVoluntary ? "Discard your answers?" : "Skip the survey?",
        message: isRepeat
          ? "You leave the survey, and your present result stays as it is."
          : "You leave the survey, and your answers so far are not saved.",
      }));
    if (!mayDiscard) return;
    if (isVoluntary) onClose();
    else skipAll();
  }

  const pages: Record<
    Step,
    { title: string; content: React.ReactNode; actions: React.ReactNode }
  > = {
    nickname: {
      title: "Pick your nickname",
      content: (
        <>
          <p className="mb-4">
            Other people see this name in the forum and on leaderboards. You can
            change it at any time in the settings.
          </p>
          <NicknameField value={newNickname} onChange={setNewNickname} />
        </>
      ),
      actions: (
        <>
          <Button onClick={() => goTo("start")}>Without nickname</Button>
          <Button
            variant="contained"
            loading={isSavingNickname}
            disabled={!newNickname.trim()}
            onClick={continueWithNickname}
          >
            Continue
          </Button>
        </>
      ),
    },
    start: {
      title: isRepeat
        ? "Answer the survey again"
        : "Which player type are you?",
      content: (
        <>
          <p>
            Say how much you agree with {statements.length} short statements,
            and we choose quests and widgets that suit you. There are no right
            or wrong answers.
            {!isVoluntary &&
              " You can also skip this and answer later in the settings."}
          </p>
          {isRepeat && (
            <p className="mt-3">
              Once you finish, the new answers replace the old ones, and your
              feedback on recommendations starts afresh. If you stop before,
              everything stays as it is.
            </p>
          )}
          <p className="mt-4 text-sm text-fg-muted">
            The statements are the{" "}
            <Link
              href="https://doi.org/10.1145/3544548.3580968"
              target="_blank"
              rel="noreferrer"
            >
              Hexad-12 scale
            </Link>{" "}
            by Krath, Altmeyer, Tondello and Nacke (2023).
          </p>
        </>
      ),
      actions: (
        <>
          <Button loading={isSending} onClick={() => void close()}>
            {isVoluntary ? "Cancel" : "Skip survey"}
          </Button>
          <Button variant="contained" onClick={() => goTo("statements")}>
            Start survey
          </Button>
        </>
      ),
    },
    statements: {
      title: "How much do you agree?",
      content: (
        <div ref={pageRef} tabIndex={-1} className="scroll-mt-6 outline-none">
          <LinearProgress
            variant="determinate"
            aria-label="Answered statements"
            value={(answeredCount / statements.length) * 100}
          />
          <p className="mt-1.5 mb-4 text-sm text-fg-muted">
            Page {page + 1} of {pageCount}
          </p>
          <div className="flex flex-col gap-6">
            {shown.map(({ id, text }) => (
              <AgreementScale
                key={id}
                statement={text}
                value={answers[id]}
                isMissing={showsMissing && !(id in answers)}
                onChange={(agreement) =>
                  setAnswers((old) => ({ ...old, [id]: agreement }))
                }
              />
            ))}
          </div>
        </div>
      ),
      actions: (
        <>
          <Button
            disabled={isSending}
            onClick={() => void close()}
            sx={{ mr: "auto" }}
          >
            {isVoluntary ? "Cancel" : "Skip survey"}
          </Button>
          {page > 0 && (
            <Button
              variant="outlined"
              disabled={isSending}
              onClick={() => turnTo(page - 1)}
            >
              Back
            </Button>
          )}
          <Button variant="contained" loading={isSending} onClick={next}>
            {isLastPage ? "Finish" : "Next"}
          </Button>
        </>
      ),
    },
    completed: {
      title: "Your player types",
      content: (
        <>
          <p className="mb-4">{RESULT_EXPLANATION}</p>
          <SurveyResult scores={scores} />
        </>
      ),
      actions: (
        <Button variant="contained" onClick={close}>
          Close
        </Button>
      ),
    },
    skipped: {
      title: "Survey skipped",
      content: (
        <p>
          You get a mix of everything for now. If you change your mind, start
          the survey in the settings under Gamification.
        </p>
      ),
      actions: (
        <Button variant="contained" onClick={close}>
          Close
        </Button>
      ),
    },
  };
  const { title, content, actions } = pages[step];

  return (
    <AppDialog open size="sm" title={title} onClose={close} actions={actions}>
      {content}
      {error && (
        <Alert severity="error" sx={{ mt: 2 }}>
          {error}
        </Alert>
      )}
    </AppDialog>
  );
}
