// Fills a running MEITREX with demo courses through its public API, see README.md.
import { byName, chaptersOf, daysFromNow, User } from "./api.mjs";
import { seedContent } from "./contents.mjs";
import { courses, player } from "./courses.mjs";
import { programmingAvailable } from "./programming.mjs";
import { play, seedForum, study } from "./work.mjs";

async function seedCourse(lecturer, definition, skipped) {
  const own = (await lecturer.memberships()).filter(({ role }) => role === "ADMINISTRATOR").map(({ course }) => course);
  const course = byName(own, definition.title) ?? (await createCourse(lecturer, definition));
  console.log(`${definition.title}: ${course.id}`);

  for (const name of definition.tutors) await addTutor(lecturer, name, course.id);
  for (const name of definition.students) await join(name, course.id);
  for (const [index, chapter] of definition.chapters.entries()) await seedChapter(lecturer, course.id, chapter, index + 1, skipped);
  if (definition.threads.length) await seedForum(course.id, definition.threads);
  await study(course.id, definition);
  // last, because some of them forbid what happens above
  await changeSettings(lecturer, course.id, definition.settings ?? {});
}

async function createCourse(lecturer, { title, description }) {
  const input = { title, description, startDate: daysFromNow(-28), endDate: daysFromNow(150), published: true };
  return (await lecturer.run("mutation($input: CreateCourseInput!) { createCourse(input: $input) { id } }", { input })).createCourse;
}

async function addTutor(lecturer, name, courseId) {
  const tutor = await User.named(name);
  if ((await tutor.memberships()).some(({ course }) => course.id === courseId)) return;
  await lecturer.run("mutation($input: CourseMembershipInput!) { createMembership(input: $input) { role } }", { input: { userId: tutor.id, courseId, role: "TUTOR" } });
}

async function join(name, courseId) {
  const student = await User.named(name);
  if ((await student.memberships()).some(({ course }) => course.id === courseId)) return;
  await student.run("mutation($id: UUID!) { joinCourse(courseId: $id) { role } }", { id: courseId });
}

async function seedChapter(lecturer, courseId, definition, number, skipped) {
  let chapter = byName(await chaptersOf(lecturer, courseId), definition.title);
  if (!chapter) {
    const { title, description, startsInDays } = definition;
    const input = { courseId, title, description, number, startDate: daysFromNow(startsInDays), endDate: daysFromNow(149) };
    const { createChapter } = await lecturer.run("mutation($input: CreateChapterInput!) { createChapter(input: $input) { id } }", { input });
    chapter = { ...createChapter, contents: [], sections: [] };
  }

  const place = { id: chapter.id, startsInDays: definition.startsInDays };
  const contentId = (content) => seedContent(lecturer, courseId, place, content, byName(chapter.contents, content.name)?.id);
  for (const { name, stages } of definition.sections) {
    const section = byName(chapter.sections, name) ?? (await createSection(lecturer, chapter.id, name));
    for (const [index, contents] of stages.entries()) {
      const requiredContents = [];
      for (const content of contents) requiredContents.push(await contentId(content));
      if (index < section.stages.length) continue;
      await lecturer.run("mutation($id: UUID!, $input: CreateStageInput!) { mutateSection(sectionId: $id) { createStage(input: $input) { id } } }", {
        id: section.id,
        input: { requiredContents, optionalContents: [] },
      });
    }
  }
  for (const content of definition.more ?? []) if (!skipped.includes(content.type)) await contentId(content);
}

async function createSection(lecturer, chapterId, name) {
  const { createSection } = await lecturer.run("mutation($input: CreateSectionInput!) { createSection(input: $input) { id } }", { input: { chapterId, name } });
  return { ...createSection, stages: [] };
}

/** Leaves alone what somebody has changed in the course since. */
async function changeSettings(lecturer, courseId, values) {
  const { adminSettings } = await lecturer.run("query($id: UUID) { adminSettings(courseId: $id) { key overriddenInCourse pinnedByDeployment } }", { id: courseId });
  for (const [key, value] of Object.entries(values)) {
    const setting = adminSettings.find((candidate) => candidate.key === key);
    if (!setting || setting.overriddenInCourse || setting.pinnedByDeployment) continue;
    await lecturer.run("mutation($key: String!, $value: JSON!, $id: UUID) { updateSetting(key: $key, value: $value, courseId: $id) { key } }", { key, value, id: courseId });
  }
}

try {
  const lecturer = await User.named("lecturer");
  const programming = await programmingAvailable(lecturer);
  if (!programming) console.log("Programming exercises are switched off here, so the demo has none.");
  for (const course of courses) await seedCourse(lecturer, course, programming ? [] : ["PROGRAMMING"]);
  await play(player);
  console.log("Done. Sign in as lecturer, tutor, student1 or student2.");
} catch (error) {
  console.error(error.message);
  process.exitCode = 1;
}
