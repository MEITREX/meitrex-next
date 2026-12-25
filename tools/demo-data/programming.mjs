// Programming exercises need more than the API: Git on this machine, and a build agent that runs the tests.
import { execFileSync } from "node:child_process";
import { mkdtemp, rm, writeFile } from "node:fs/promises";
import { tmpdir } from "node:os";
import { join } from "node:path";
import { eventually, User } from "./api.mjs";

const BUILD_SECONDS = 180;

export async function programmingAvailable(lecturer) {
  const { publicSettings } = await lecturer.run("{ publicSettings { key value } }");
  return publicSettings.some(({ key, value }) => key === "programming.available" && value === true);
}

/** Pushes the solutions one after another, each after the build of the one before, so that every one gets a result. */
export async function pushSolutions(id, { name: title, pushes }, teacher) {
  const isReady = async () => (await exerciseOf(teacher, id, "ready")).ready;
  if (!(await isReady())) {
    console.log(`Waiting until "${title}" is built ...`);
    if (!(await eventually(BUILD_SECONDS, isReady))) return console.warn(`"${title}" has no submissions, because no build agent has built it. Start one, and this script again.`);
  }
  for (const [name, solutions] of Object.entries(pushes)) {
    const student = await User.named(name);
    const { startProgrammingExercise: participation } = await student.run(
      "mutation($id: UUID!) { startProgrammingExercise(assessmentId: $id) { submissionCount repository { id } } }",
      { id },
    );
    for (const solution of solutions.slice(participation.submissionCount)) {
      await push(student, participation.repository.id, solution);
      const built = await eventually(BUILD_SECONDS, async () => {
        const { submissions } = (await exerciseOf(student, id, "myParticipation { submissions(first: 1) { build { state } } }")).myParticipation;
        return submissions[0] && !["QUEUED", "RUNNING"].includes(submissions[0].build.state);
      });
      if (!built) return console.warn(`The build of ${name} for "${title}" is not finished yet.`);
    }
  }
}

async function exerciseOf(user, id, fields) {
  const data = await user.run(`query($id: UUID!) { findAssignmentsByAssessmentIds(assessmentIds: [$id]) { programmingExercise { ${fields} } } }`, { id });
  return data.findAssignmentsByAssessmentIds[0].programmingExercise;
}

async function push(student, repositoryId, { file, content, message }) {
  const { gitCredential } = await student.run("mutation($id: UUID!) { gitCredential(repositoryId: $id) { username token cloneUrl } }", { id: repositoryId });
  const authorization = Buffer.from(`${gitCredential.username}:${gitCredential.token}`).toString("base64");
  const directory = await mkdtemp(join(tmpdir(), "meitrex-demo-"));
  const env = {
    ...process.env,
    // independent of the configuration of whoever runs this, and without the token in the list of processes
    GIT_CONFIG_GLOBAL: "/dev/null",
    GIT_CONFIG_NOSYSTEM: "1",
    GIT_TERMINAL_PROMPT: "0",
    GIT_CONFIG_COUNT: "1",
    GIT_CONFIG_KEY_0: "http.extraHeader",
    GIT_CONFIG_VALUE_0: `Authorization: Basic ${authorization}`,
    GIT_AUTHOR_NAME: student.name,
    GIT_AUTHOR_EMAIL: `${student.name}@example.org`,
    GIT_COMMITTER_NAME: student.name,
    GIT_COMMITTER_EMAIL: `${student.name}@example.org`,
  };
  const git = (...args) => execFileSync("git", args, { cwd: directory, env, stdio: ["ignore", "ignore", "pipe"] });
  try {
    git("clone", "--quiet", gitCredential.cloneUrl, ".");
    await writeFile(join(directory, file), content);
    git("commit", "--quiet", "--all", "--message", message);
    git("push", "--quiet", "origin", "HEAD");
  } finally {
    await rm(directory, { recursive: true });
  }
}
