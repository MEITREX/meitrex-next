/** Follow-up achievements have the same name with a number at the end. */
const images = Object.entries({
  "Quiz Master": "/achievements/quiz-master.svg",
  "Forum Answer": "/achievements/forum-answer.svg",
  "Login Achievement": "/achievements/login-achievement.svg",
  Quizzer: "/achievements/quizzer.svg",
  Gambler: "/achievements/gambler.webp",
  "A First Start": "/achievements/a-first-start.webp",
  "Fast Fashion": "/achievements/fast-fashion.webp",
  Curious: "/achievements/curious.webp",
});

export function achievementImage(name: string): string | undefined {
  return images.find(([start]) => name.startsWith(start))?.[1];
}
