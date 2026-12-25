import type { Pages } from "./index.ts";
import { classesIn, docBefore } from "./kotlin.ts";
import { cell, code, find, page, read, table } from "./sources.ts";

const file = "backend/contracts/src/main/kotlin/de/unistuttgart/iste/meitrex/contracts/event/Events.kt";

export function eventPages(): Pages {
  const source = read(file);
  const all = classesIn(source);
  const events = all.filter((it) => /^ : DomainEvent\b/.test(source.slice(it.end)) && !isNested(source, it.start));
  if (events.length < 10) throw new Error(`Only ${events.length} events found in ${file}. Has its form changed?`);

  const uses = usesOfEvents();
  let text = page(
    "Events",
    "What modules tell each other. How to publish and listen: [Events](../development/events.md).",
    [file],
  );

  let section = "";
  for (const event of events) {
    const name = [...source.slice(0, event.start).matchAll(/^\/\/ --- (.+) ---$/gm)].at(-1)?.[1] ?? "Other";
    if (name !== section) text += `\n## ${heading((section = name))}\n`;
    const publishers = [...(uses.published.get(event.name) ?? [])];
    const listeners = [...(uses.heard.get(event.name) ?? [])];
    text += `\n### ${event.name}\n`;
    if (event.doc) text += `\n${cell(event.doc)}\n`;
    text += `\nPublished by: ${publishers.join(", ") || "nobody at the moment"}  \n`;
    text += `Listeners: ${listeners.join(", ") || "none"}\n\n`;
    text += table(["Field", "Type", "Meaning"], event.parameters.map((it) => [code(it.name), code(it.type), cell(it.doc)])) + "\n";
    for (const inner of classesIn(event.body)) {
      text += `\nFields of \`${inner.name}\`:${inner.doc ? ` ${cell(inner.doc)}` : ""}\n\n`;
      text += table(["Field", "Type", "Meaning"], inner.parameters.map((it) => [code(it.name), code(it.type), cell(it.doc)])) + "\n";
    }
  }

  const others = all.filter((it) => !events.includes(it) && !isNested(source, it.start));
  if (others.length) text += "\n## Types used in events\n";
  for (const type of others) {
    text += `\n### ${type.name}\n${type.doc ? `\n${cell(type.doc)}\n` : ""}\n`;
    text += table(["Field", "Type", "Meaning"], type.parameters.map((it) => [code(it.name), code(it.type), cell(it.doc)])) + "\n";
  }
  for (const [, name, values] of source.matchAll(/^enum class (\w+) \{([^}]+)\}/gm)) {
    const doc = docBefore(source.slice(0, source.indexOf(`enum class ${name} `)));
    text += `\n### ${name}\n${doc ? `\n${cell(doc)}\n` : ""}\n${values.split(",").map((it) => code(it.trim())).join(", ")}\n`;
  }
  return new Map([["reference/events.md", text]]);
}

const isNested = (source: string, start: number) => /^[ \t]/.test(source.slice(start));
const heading = (name: string) => (name === "ai" ? "AI" : name[0].toUpperCase() + name.slice(1));

/** Which module creates an event, and which one has a listener for it. */
function usesOfEvents() {
  const published = new Map<string, Set<string>>();
  const heard = new Map<string, Set<string>>();
  const add = (map: Map<string, Set<string>>, event: string, module: string) => map.set(event, (map.get(event) ?? new Set()).add(module));
  for (const path of find("backend/{modules/*,platform}/src/main/**/*.kt")) {
    const text = read(path);
    const module = path.split("/")[path.startsWith("backend/modules") ? 2 : 1];
    for (const [, event] of text.matchAll(/(?<![.\w])(\w+Event)\(/g)) add(published, event, module);
    for (const [, event] of text.matchAll(/@ApplicationModuleListener\s+(?:\S+\s+)*?fun \w+\(\w+: (\w+)\)/g)) add(heard, event, module);
  }
  return { published, heard };
}
