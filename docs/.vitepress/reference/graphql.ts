import {
  type ConstDirectiveNode,
  type DefinitionNode,
  type FieldDefinitionNode,
  type InputValueDefinitionNode,
  Kind,
  type TypeNode,
  parse,
  print,
} from "graphql";
import type { Pages } from "./index.ts";
import { cell, code, escape, find, page, read, table } from "./sources.ts";

const root = "backend/schema/src/main/resources/graphql";

const areas: Record<string, { title: string; about: string }> = {
  course: { title: "Courses", about: "Courses, chapters, memberships." },
  content: { title: "Contents", about: "Contents, sections, stages, skills, progress and suggestions." },
  media: { title: "Media, forum, submissions", about: "Files and their upload, the forum, and exercises to which students upload files." },
  quiz: { title: "Quizzes", about: "Quizzes, their questions, and the check of answers." },
  flashcard: { title: "Flashcards", about: "Flashcard sets and learning with them." },
  assignment: { title: "Assignments and UML", about: "Exercise sheets, their grading, and UML exercises." },
  programming: { title: "Programming exercises", about: "Programming exercises, repositories, submissions and their results." },
  skilllevel: { title: "Skill levels", about: "How well a user masters a skill." },
  reward: { title: "Reward scores", about: "Health, fitness, growth, strength and power in a course." },
  gamification: { title: "Gamification", about: "Points, achievements, quests, items, leaderboards and player types." },
  notification: { title: "Notifications", about: "Notifications of the current user." },
  ai: { title: "AI, search and tutor", about: "Search by meaning, processed documents, and the tutor." },
  user: { title: "Users", about: "Names, own data and preferences of users." },
  platform: { title: "Settings", about: "Settings that administrators change while the platform runs." },
  common: { title: "Shared types", about: "Paging, sorting, filters, scalars and the enums that several areas use." },
};

export const areaTitles = () => Object.entries(areas).map(([area, { title }]) => [area, title] as const);

type Field = { area: string; node: FieldDefinitionNode | InputValueDefinitionNode };
type Type = { name: string; area: string; kind: string; doc: string; fields: Field[]; values: { name: string; doc: string }[]; members: string[]; interfaces: string[] };

const kinds: Record<string, string> = {
  [Kind.OBJECT_TYPE_DEFINITION]: "Types",
  [Kind.INTERFACE_TYPE_DEFINITION]: "Types",
  [Kind.UNION_TYPE_DEFINITION]: "Types",
  [Kind.INPUT_OBJECT_TYPE_DEFINITION]: "Inputs",
  [Kind.ENUM_TYPE_DEFINITION]: "Enums",
  [Kind.SCALAR_TYPE_DEFINITION]: "Scalars",
};
const operations = ["Query", "Mutation", "Subscription"];
const isOperation = (type: string) => operations.includes(type) || type.endsWith("Mutation");

export function graphqlPages(): Pages {
  const types = schema();
  const used = [...new Set([...types.values()].flatMap((type) => [type.area, ...type.fields.map((it) => it.area)]))];
  const unknown = used.filter((area) => !areas[area]);
  if (unknown.length) throw new Error(`graphql.ts needs a title for ${unknown.join(", ")}`);

  const pages: Pages = new Map();
  for (const area of Object.keys(areas).filter((it) => used.includes(it))) pages.set(`reference/graphql/${area}.md`, areaPage(area, types));
  pages.set("reference/graphql/index.md", overview(types));
  return pages;
}

/** All types with the fields that every area adds to them. */
function schema() {
  const types = new Map<string, Type>();
  const files = find(`${root}/*/*.graphqls`).map((path) => ({ area: path.split("/").at(-2)!, nodes: parse(read(path), { noLocation: true }).definitions }));
  const each = (accept: (node: DefinitionNode, area: string) => void) => files.forEach(({ area, nodes }) => nodes.forEach((it) => accept(it, area)));

  each((node, area) => {
    if (!(node.kind in kinds) || !("name" in node) || !node.name) return;
    types.set(node.name.value, {
      name: node.name.value,
      area,
      kind: kinds[node.kind],
      doc: "description" in node ? (node.description?.value ?? "") : "",
      fields: [],
      values: node.kind === Kind.ENUM_TYPE_DEFINITION ? (node.values ?? []).map((it) => ({ name: it.name.value, doc: it.description?.value ?? "" })) : [],
      members: node.kind === Kind.UNION_TYPE_DEFINITION ? (node.types ?? []).map((it) => it.name.value) : [],
      interfaces: "interfaces" in node ? (node.interfaces ?? []).map((it) => it.name.value) : [],
    });
  });
  each((node, area) => {
    if (!("fields" in node) || !("name" in node) || !node.name) return;
    types.get(node.name.value)!.fields.push(...(node.fields ?? []).map((field) => ({ area, node: field })));
  });
  return types;
}

function overview(types: Map<string, Type>) {
  let text = page("GraphQL API", "Every query, mutation, subscription and type of the core, by area.", [root]);
  text += `
All requests go to \`/graphql\`, subscriptions to \`/graphql-ws\`. Each needs the access token of a signed-in user. How to page,
sort and handle errors: [GraphQL conventions](../../development/graphql.md). Who may do what: [Permissions](../../development/permissions.md).

A line **Access** repeats the rule from the schema. Where it is missing, the schema says nothing about a rule; that does not
mean that there is none, because the server checks every request.

`;
  const count = (area: string, kind: string) =>
    [...types.values()].filter((it) => (kind === "Mutation" ? it.name.endsWith(kind) : it.name === kind)).flatMap((it) => it.fields).filter((it) => it.area === area).length;
  const rows = Object.entries(areas).map(([area, { title, about }]) => [
    `[${title}](./${area}.md)`,
    cell(about),
    `${count(area, "Query")} / ${count(area, "Mutation")} / ${count(area, "Subscription")}`,
  ]);
  text += table(["Area", "About", "Queries / mutations / subscriptions"], rows) + "\n";

  text += "\n## All queries, mutations and subscriptions\n";
  for (const kind of ["Query", "Mutation", "Subscription"]) {
    const fields = types.get(kind)!.fields.map((it) => `[\`${it.node.name.value}\`](./${it.area}.md#${anchor(kind, it.node.name.value)})`);
    text += `\n**${plural(kind)}:** ${fields.sort().join(", ")}\n`;
  }
  return text;
}

function areaPage(area: string, types: Map<string, Type>) {
  const { title, about } = areas[area];
  let text = page(`${title} in the GraphQL API`, about, [`${root}/${area}`]);
  const own = [...types.values()].filter((it) => it.area === area && !isOperation(it.name));

  for (const type of [...operations.map((it) => types.get(it)!), ...[...types.values()].filter((it) => !operations.includes(it.name) && isOperation(it.name))]) {
    const fields = type.fields.filter((it) => it.area === area);
    if (!fields.length) continue;
    text += `\n## ${operations.includes(type.name) ? plural(type.name) : `${type.name} {#type-${type.name.toLowerCase()}}`}\n`;
    if (!operations.includes(type.name)) {
      const [opener] = types.get("Mutation")!.fields.filter((it) => named(it.node.type) === type.name);
      const owner = opener ?? [...types.values()].flatMap((it) => (it.name.endsWith("Mutation") ? it.fields : [])).find((it) => named(it.node.type) === type.name);
      if (owner) text += `\nMutations inside \`${owner.node.name.value} { … }\`.\n`;
      if (type.doc) text += `\n${description(type.doc)}\n`;
    }
    for (const { node } of fields) text += operation(type.name, node as FieldDefinitionNode, types);
  }

  const added = [...types.values()].filter((it) => it.area !== area && !isOperation(it.name) && it.fields.some((field) => field.area === area));
  if (added.length) {
    text += "\n## Fields added to other types\n\n";
    for (const type of added) {
      const names = type.fields.filter((it) => it.area === area).map((it) => code(it.node.name.value));
      text += `- ${link(type.name, types)}: ${names.join(", ")}\n`;
    }
  }

  for (const kind of new Set(Object.values(kinds))) {
    const ofKind = own.filter((it) => it.kind === kind).sort((a, b) => a.name.localeCompare(b.name));
    if (ofKind.length) text += `\n## ${kind}\n`;
    for (const type of ofKind) text += typeText(type, types);
  }
  return text;
}

function operation(owner: string, node: FieldDefinitionNode, types: Map<string, Type>) {
  let text = `\n### ${node.name.value} {#${anchor(owner, node.name.value)}}\n`;
  const old = deprecated(node.directives);
  if (old) text += `\n**Deprecated.** ${escape(old)}\n`;
  if (node.description) text += `\n${description(node.description.value)}\n`;
  if (node.arguments?.length) text += `\n${fieldTable("Argument", node.arguments.map((it) => ({ area: "", node: it })), types)}\n`;
  return `${text}\nReturns ${typeLink(node.type, types)}\n`;
}

function typeText(type: Type, types: Map<string, Type>) {
  let text = `\n### ${type.name} {#type-${type.name.toLowerCase()}}\n`;
  if (type.doc) text += `\n${description(type.doc)}\n`;
  if (type.interfaces.length) text += `\nImplements ${type.interfaces.map((it) => link(it, types)).join(", ")}\n`;
  const implementing = [...types.values()].filter((it) => it.interfaces.includes(type.name)).map((it) => it.name);
  const members = [...type.members, ...implementing];
  if (members.length) text += `\nOne of ${members.map((it) => link(it, types)).join(", ")}\n`;
  if (type.fields.length) text += `\n${fieldTable("Field", type.fields.map((it) => ({ ...it, area: it.area === type.area ? "" : it.area })), types)}\n`;
  if (type.values.some((it) => it.doc)) text += `\n${table(["Value", "Meaning"], type.values.map((it) => [code(it.name), cell(it.doc)]))}\n`;
  else if (type.values.length) text += `\n${type.values.map((it) => code(it.name)).join(", ")}\n`;
  return text;
}

function fieldTable(head: string, fields: Field[], types: Map<string, Type>) {
  const rows = fields.map(({ area, node }) => {
    const { text, access } = parts(node.description?.value ?? "");
    const notes = [
      deprecated(node.directives) && `**Deprecated.** ${cell(deprecated(node.directives)!)}`,
      cell(text),
      access && `**Access:** ${cell(access)}`,
      node.kind === Kind.INPUT_VALUE_DEFINITION && node.defaultValue && `Default: ${code(print(node.defaultValue))}.`,
      limits(node.directives),
      node.kind === Kind.FIELD_DEFINITION && node.arguments?.length && `Arguments: ${node.arguments.map((it) => `${code(it.name.value)} ${typeLink(it.type, types)}`).join(", ")}.`,
      area && `Added by [${areas[area].title}](./${area}.md).`,
    ];
    return [code(node.name.value), typeLink(node.type, types), notes.filter(Boolean).join(" ")];
  });
  return table([head, "Type", "Meaning"], rows);
}

/** The schema marks the rule for access with a lock; it is the end of the text or of a paragraph. */
function parts(text: string) {
  const access: string[] = [];
  const rest = text.replace(/🔒\s*([\s\S]*?)(?=\n\s*\n|🔒|$)/g, (_, rule: string) => (access.push(rule.trim()), ""));
  return { text: rest.trim(), access: access.join(" ") };
}

function description(source: string) {
  const { text, access } = parts(source);
  return [text && escape(text), access && `**Access:** ${escape(access)}`].filter(Boolean).join("\n\n");
}

const plural = (kind: string) => (kind === "Query" ? "Queries" : `${kind}s`);
const anchor = (owner: string, name: string) => `${owner}-${name}`.toLowerCase();
const named = (type: TypeNode): string => (type.kind === Kind.NAMED_TYPE ? type.name.value : named(type.type));

function link(name: string, types: Map<string, Type>) {
  const type = types.get(name);
  return type ? `[${name}](./${type.area}.md#type-${name.toLowerCase()})` : code(name);
}

function typeLink(type: TypeNode, types: Map<string, Type>) {
  const text = print(type).replace(/[[\]]/g, (c) => `&#${c.charCodeAt(0)};`);
  const target = types.get(named(type));
  return target ? `[${text}](./${target.area}.md#type-${target.name.toLowerCase()})` : text;
}

const deprecated = (directives?: readonly ConstDirectiveNode[]) => {
  const directive = directives?.find((it) => it.name.value === "deprecated");
  return directive && (value(directive, "reason") ?? "Will be removed.");
};

const value = (directive: ConstDirectiveNode, name: string) => {
  const found = directive.arguments?.find((it) => it.name.value === name)?.value;
  return found && "value" in found ? String(found.value) : undefined;
};

function limits(directives: readonly ConstDirectiveNode[] = []) {
  return directives
    .map((it) => {
      const min = value(it, "min");
      const max = value(it, "max");
      switch (it.name.value) {
        case "NotBlank":
          return "Not blank.";
        case "NotEmpty":
        case "ContainerNotEmpty":
          return "Not empty.";
        case "Positive":
          return "At least 1.";
        case "PositiveOrZero":
          return "At least 0.";
        case "Pattern":
          return `Pattern: ${code(value(it, "regexp")!)}.`;
        case "Range":
          return `From ${min ?? 0} to ${max}.`;
        case "Size":
        case "ContainerSize": {
          const unit = it.name.value === "Size" ? "characters" : "entries";
          return [Number(min) > 0 && `At least ${min} ${unit}.`, max && `At most ${max} ${unit}.`].filter(Boolean).join(" ");
        }
        case "deprecated":
        case "skipcodegen":
        case "specifiedBy":
          return "";
        default:
          return `${code(print(it).replaceAll("|", "\\|"))}.`;
      }
    })
    .filter(Boolean)
    .join(" ");
}
