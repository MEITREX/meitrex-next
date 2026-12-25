import { rich } from "./api.mjs";

const clozeParts = (text) => text.split(/\[\[(.+?)\]\]/).map((part, index) => ({ part, blank: index % 2 === 1 })).filter(({ part }) => part !== "");

/** How a question is created, and how a student who knows the solution answers it. */
export const QUESTION_TYPES = {
  choice: {
    create: ({ text, answers }) => ({
      type: "MultipleChoice",
      input: { text: rich(text), answers: answers.map((answer) => ({ answerText: rich(answer.replace(/^\+/, "")), correct: answer.startsWith("+") })) },
    }),
    answer: ({ answers }, question) => {
      const correct = answers.filter((answer) => answer.startsWith("+")).map((answer) => answer.slice(1));
      return { selectedAnswerIds: question.answers.filter(({ answerText }) => correct.includes(answerText[0].children[0].text)).map(({ answerId }) => answerId) };
    },
  },
  cloze: {
    create: ({ text, wrong }) => ({
      type: "Cloze",
      input: {
        clozeElements: clozeParts(text).map(({ part, blank }) => (blank ? { type: "BLANK", correctAnswer: part } : { type: "TEXT", text: rich(part) })),
        additionalWrongAnswers: wrong,
        showBlanksList: true,
      },
    }),
    answer: ({ text }) => ({ blanks: clozeParts(text).flatMap(({ part, blank }, elementIndex) => (blank ? [{ elementIndex, answer: part }] : [])) }),
  },
  pairs: {
    create: ({ text, associations }) => ({ type: "Association", input: { text: rich(text), correctAssociations: associations.map(([left, right]) => ({ left, right })) } }),
    answer: ({ associations }) => ({ associations: associations.map(([left, right]) => ({ left, right })) }),
  },
  exact: {
    create: ({ text, answers }) => ({ type: "ExactAnswer", input: { text: rich(text), correctAnswers: answers, caseSensitive: false } }),
    answer: ({ answers }) => ({ text: answers[0] }),
  },
  number: {
    create: ({ text, answer, tolerance }) => ({ type: "Numeric", input: { text: rich(text), correctAnswer: answer, tolerance } }),
    answer: ({ answer }) => ({ number: answer }),
  },
  open: {
    create: ({ text, solution }) => ({ type: "SelfAssessment", input: { text: rich(text), solutionSuggestion: rich(solution) } }),
    answer: () => ({ selfAssessedCorrect: true }),
  },
};
