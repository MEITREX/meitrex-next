// Makes the pictures of the user manual, docs/public/guide/*.webp, from a running system with the demo data.
//
//   node ../tools/demo-data/seed.mjs             once, fills the system
//   pnpm exec playwright install chromium        once
//   node scripts/screenshots.mjs                 all pictures
//   node scripts/screenshots.mjs quiz-question   only these
//
// MEITREX_URL (http://localhost:3005) and MEITREX_PASSWORD (meitrex-demo) name another system. The script only looks: it
// saves and submits nothing. Courses that are not in the demo data are hidden.
import { mkdir, writeFile } from "node:fs/promises";
import { chromium } from "playwright";

const BASE = process.env.MEITREX_URL ?? "http://localhost:3005";
const PASSWORD = process.env.MEITREX_PASSWORD ?? "meitrex-demo";
const TARGET = new URL("../public/guide/", import.meta.url);
const SIZES = { desktop: { width: 1366, height: 850 }, phone: { width: 375, height: 740 } };
const SE = "Software Engineering Fundamentals";
const DEMO_COURSES = [SE, "DevOps and Software Quality", "Scientific Writing for Engineers"];

const link = (page, title) => page.locator("a[href]").filter({ hasText: title }).first();
const button = (page, name) => page.getByRole("button", { name }).first();
/** The white area with the page, without the menu. */
const sheet = (page) => page.locator(".rounded-sheet").first();
const dialog = (page) => page.getByRole("dialog").last();
const openTab = (page, name) => page.getByRole("tab", { name }).click();
const openChapter = async (page, name) => {
  const chapter = button(page, name);
  if ((await chapter.getAttribute("aria-expanded")) !== "true") await chapter.click();
};
/** Opens a topic of the settings and scrolls it to the top. */
const openTopic = async (page, name) => {
  const heading = button(page, name);
  await heading.click();
  await page.waitForTimeout(800);
  await heading.evaluate((element) => element.scrollIntoView({ block: "start" }));
  return sheet(page);
};

/**
 * One picture: who looks at which page. `path` is an address, or the title of a content of the course.
 * `prepare` brings the page into the state to show and may return the element to cut out; without one it is the window.
 */
const PICTURES = [
  // students
  { name: "student-dashboard", role: "student1", path: "/" },
  { name: "student-course", role: "student1", path: "course:" },
  {
    name: "student-chapters",
    role: "student1",
    path: "course:",
    height: 1250,
    prepare: async (page) => {
      await openChapter(page, /^1\. Requirements/);
      return page.locator("main section, main li, main article").filter({ hasText: "1. Requirements" }).filter({ hasText: "Stage 3" }).last();
    },
  },
  { name: "phone-course", role: "student1", size: "phone", path: "course:" },
  { name: "phone-menu", role: "student1", size: "phone", path: "course:", prepare: (page) => button(page, /profile/i).click() },
  { name: "quiz-question", role: "student1", path: "Kinds of requirements", prepare: sheet },
  {
    name: "quiz-check",
    role: "student1",
    path: "Kinds of requirements",
    prepare: async (page) => {
      await page.getByRole("checkbox").first().click();
      while (await button(page, "Next").isVisible()) await button(page, "Next").click();
      await button(page, /check my answers/i).click();
      return sheet(page);
    },
  },
  { name: "flashcard", role: "student1", path: "Four patterns to know", prepare: async (page) => { await button(page, /show the answer/i).click(); return sheet(page); } },
  { name: "media", role: "student1", path: "Equivalence classes and boundaries" },
  { name: "exercise-sheet", role: "student1", path: "Exercise sheet 1", prepare: sheet },
  { name: "submission", role: "student1", path: "Test plan for the library", prepare: sheet },
  { name: "uml-exercise", role: "student1", path: "Class diagram of the library", wait: 6000, height: 780 },
  { name: "programming-exercise", role: "student1", path: "Binary search in Python" },
  { name: "tutor-chat", role: "student1", path: "course:", prepare: (page) => button(page, "Ask the tutor").click() },
  { name: "forum", role: "student1", path: "course:/forum" },
  { name: "statistics", role: "student1", path: "course:/statistics" },
  { name: "items-shop", role: "student1", path: "/items/shop/picture" },
  { name: "settings-gamification", role: "student1", path: "/settings/gamification", prepare: sheet },
  // lecturers
  { name: "lecturer-course", role: "lecturer", path: "course:", prepare: (page) => openChapter(page, /^1\. Requirements/) },
  {
    name: "stage-dialog",
    role: "lecturer",
    path: "course:",
    prepare: async (page) => { await openChapter(page, /^1\. Requirements/); await button(page, "Edit contents").click(); return dialog(page); },
  },
  {
    name: "file-dialog",
    role: "lecturer",
    path: "course:",
    prepare: async (page) => {
      await openChapter(page, /^1\. Requirements/);
      await button(page, "Create content").click();
      await page.getByRole("menuitem", { name: "Media" }).click();
      await dialog(page).getByRole("button", { name: /files/i }).first().click();
      await settle(page);
      return dialog(page);
    },
  },
  { name: "quiz-editor", role: "lecturer", path: "Kinds of requirements", prepare: sheet },
  { name: "flashcard-editor", role: "lecturer", path: "Four patterns to know", prepare: sheet },
  { name: "grading-table", role: "lecturer", path: "Exercise sheet 1", prepare: sheet },
  { name: "submissions-list", role: "lecturer", path: "course:/submissions", prepare: sheet },
  { name: "submission-grading", role: "lecturer", path: "course:/submissions", prepare: async (page) => { await sheet(page).getByText("Student, Sam").first().click(); return dialog(page); } },
  { name: "uml-solutions", role: "lecturer", path: "Class diagram of the library", prepare: async (page) => { await openTab(page, /solutions/i); return sheet(page); } },
  { name: "programming-setup", role: "lecturer", path: "Binary search in Python", prepare: sheet },
  { name: "programming-tests", role: "lecturer", path: "Binary search in Python", prepare: async (page) => { await openTab(page, /tests/i); return sheet(page); } },
  { name: "programming-students", role: "lecturer", path: "Binary search in Python", prepare: async (page) => { await openTab(page, /students/i); return sheet(page); } },
  { name: "add-members", role: "lecturer", path: "course:/members", prepare: async (page) => { await button(page, "Add members").click(); return dialog(page); } },
  { name: "course-settings", role: "lecturer", path: "course:/settings", prepare: (page) => openTopic(page, /^Contents/) },
  // administrators
  { name: "admin-settings", role: "admin", path: "/admin/settings" },
  { name: "admin-gamification", role: "admin", path: "/admin/settings", prepare: (page) => openTopic(page, /^Gamification/) },
  { name: "admin-ai-status", role: "admin", path: "/admin/settings", height: 575, prepare: (page) => openTopic(page, /^AI status/) },
];

async function signIn(role, size) {
  const context = await browser.newContext({
    viewport: SIZES[size],
    isMobile: size === "phone",
    hasTouch: size === "phone",
    deviceScaleFactor: size === "phone" ? 2 : 1,
    colorScheme: "light",
    reducedMotion: "reduce",
    locale: "en-GB",
    timezoneId: "Europe/Berlin",
  });
  const page = await context.newPage();
  page.setDefaultTimeout(15000);
  await page.goto(BASE);
  await page.fill("[name=username]", role);
  await page.fill("[name=password]", PASSWORD);
  await Promise.all([page.waitForURL((url) => url.href.startsWith(BASE) && !url.search.includes("code=")), page.click("#kc-login, [type=submit]")]);
  await settle(page);
  return page;
}

async function settle(page, pause = 1200) {
  await page.waitForLoadState("networkidle", { timeout: 8000 }).catch(() => {});
  await page.getByText("Loading", { exact: true }).first().waitFor({ state: "hidden", timeout: 15000 }).catch(() => {});
  await page.waitForTimeout(pause);
}

/** The addresses of the course and its contents by title, as a student sees them. */
async function findAddresses() {
  const page = await signIn("student1", "desktop");
  await page.goto(`${BASE}/courses`);
  await settle(page);
  const course = new URL(await link(page, SE).getAttribute("href"), BASE).pathname;
  await page.goto(`${BASE}${course}/chapters`);
  await settle(page);
  await button(page, "Open all").click();
  await settle(page);
  const contents = await page.locator(`a[href^="${course}/"]`).evaluateAll((links) => links.map((a) => [a.textContent, a.getAttribute("href")]));
  await page.context().close();
  return (path) => {
    if (path.startsWith("/")) return path;
    if (path.startsWith("course:")) return course + path.slice("course:".length);
    const found = contents.find(([text]) => text.includes(path));
    if (!found) throw new Error(`The course has no open content "${path}". Is this a system with the demo data?`);
    return found[1];
  };
}

/** Hides courses that are not in the demo data, and in cut out pictures the button of the tutor, which floats above the page. */
const tidy = (page, isCut) =>
  page.evaluate(([demo, isCut]) => {
    const hide = (element) => element?.style.setProperty("display", "none");
    const shown = (element) => element.style.display !== "none";
    for (const a of document.querySelectorAll('a[href^="/courses/"]')) {
      const isCourse = /^\/courses\/[0-9a-f-]{36}$/.test(a.getAttribute("href"));
      const entry = a.closest("li") ?? (a.closest(".rounded-sheet") ? null : a);
      if (isCourse && entry && !demo.some((title) => entry.textContent.includes(title))) hide(entry);
    }
    for (const list of document.querySelectorAll("ul")) if (list.children.length && ![...list.children].some(shown)) hide(list.closest("section") ?? list);
    if (isCut) for (const b of document.querySelectorAll("button")) if (b.textContent.trim() === "Ask the tutor") b.style.visibility = "hidden";
  }, [DEMO_COURSES, isCut]);

/** The visible part of an element, without the empty space at its end. */
async function cut(page, element) {
  const clip = await element.evaluate((box) => {
    const outer = box.getBoundingClientRect();
    const inside = [...box.querySelectorAll("*")].filter((e) => !e.childElementCount && getComputedStyle(e).visibility !== "hidden").map((e) => e.getBoundingClientRect().bottom);
    const top = Math.max(outer.top, 0);
    const bottom = Math.min(outer.bottom, innerHeight, Math.max(...inside) + 24);
    return { x: Math.max(outer.left, 0), y: top, width: Math.min(outer.width, innerWidth), height: bottom - top };
  });
  return page.screenshot({ clip, animations: "disabled", caret: "hide" });
}

/** Playwright can't write WebP, but the browser can. */
async function toWebp(png) {
  const page = await browser.newPage();
  const data = await page.evaluate(async (source) => {
    const image = await createImageBitmap(await (await fetch(source)).blob());
    const canvas = Object.assign(document.createElement("canvas"), { width: image.width, height: image.height });
    canvas.getContext("2d").drawImage(image, 0, 0);
    return canvas.toDataURL("image/webp", 0.85);
  }, `data:image/png;base64,${png.toString("base64")}`);
  await page.close();
  return Buffer.from(data.split(",")[1], "base64");
}

const browser = await chromium.launch();
const wanted = process.argv.slice(2);
const failed = [];
try {
  await mkdir(TARGET, { recursive: true });
  const addressOf = await findAddresses();
  const pages = {};
  for (const { name, role, size = "desktop", path, prepare, wait, height } of PICTURES) {
    if (wanted.length && !wanted.includes(name)) continue;
    try {
      const page = (pages[`${role} ${size}`] ??= await signIn(role, size));
      await page.setViewportSize({ ...SIZES[size], ...(height && { height }) });
      await page.goto(BASE + addressOf(path));
      await settle(page, wait);
      const element = await prepare?.(page);
      await settle(page);
      await tidy(page, Boolean(element));
      await page.mouse.move(0, 0);
      const picture = element ? await cut(page, element) : await page.screenshot({ animations: "disabled", caret: "hide" });
      const webp = await toWebp(picture);
      await writeFile(new URL(`${name}.webp`, TARGET), webp);
      console.log(`${name}.webp  ${Math.round(webp.length / 1024)} KB`);
    } catch (error) {
      failed.push(name);
      console.error(`${name}: ${error.message.split("\n").slice(0, 4).join(" ")}`);
    }
  }
} finally {
  await browser.close();
}
if (failed.length) {
  console.error(`Not made: ${failed.join(", ")}`);
  process.exitCode = 1;
}
