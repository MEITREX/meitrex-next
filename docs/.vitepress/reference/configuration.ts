import type { Pages } from "./index.ts";
import { type KotlinClass, classesIn } from "./kotlin.ts";
import { cell, code, find, page, read, table } from "./sources.ts";

type Variable = { name: string; default: string; meaning: string };

/** Properties that no class with a comment declares; the code reads them by name. */
const meanings: Record<string, string> = {
  "meitrex.ai.ingestion.poll-interval": "How often the queue is asked for new files and other jobs.",
  "meitrex.course.chapter-announcement-interval": "How often the core looks for chapters that open, to tell the members.",
  "meitrex.graphql.max-result-nodes": "An answer with more values than this is refused.",
  "meitrex.media.upload-check-interval": "How often the core looks for finished uploads, and for files to delete.",
  "meitrex.reward.calculation-cron": "When health and fitness fall, once a day. Second, minute, hour, day, month, day of the week.",
};

const titles: Record<string, string> = {
  spring: "Database and sign-in",
  "meitrex.web": "Addresses and limits of the API",
  "meitrex.keycloak": "Users from Keycloak",
  "meitrex.user": "Users",
  "meitrex.storage": "Object storage",
  "meitrex.docproc": "Document processing",
  "meitrex.ai": "AI",
  "meitrex.programming": "Programming exercises",
  "meitrex.settings": "Fixed settings",
  "meitrex.events": "Events",
  "meitrex.assignment": "UML evaluation",
  "meitrex.graphql": "GraphQL",
  "meitrex.media": "Files",
  "meitrex.course": "Courses",
  "meitrex.reward": "Reward scores",
  "meitrex.agent": "Build agent",
};

export function configurationPages(): Pages {
  let text = page(
    "Environment variables",
    "What an operator sets when a container starts. What administrators change in the running application is listed under [Settings](settings.md).",
    ["backend", "frontend/README.md", "services/docproc/README.md"],
  );
  text += `
The Helm chart and Docker Compose set the variables they need; look there first:
[Kubernetes](../operations/kubernetes.md), [Docker Compose](../operations/compose.md).

## Core

Each variable stands for a property of Spring Boot: \`MEITREX_AI_BASE_URL\` is \`meitrex.ai.base-url\`. Lists are separated by
commas. Durations are written like \`10s\`, \`5m\` or \`1h\`. Properties that end in \`[…]\` hold several
values, each with a key of its own. Write them as JSON into \`SPRING_APPLICATION_JSON\`: \`core.config\` in the chart, \`CORE_CONFIG_JSON\` with Compose.
`;
  const groups = coreVariables();
  for (const prefix of groups.keys()) if (!titles[prefix]) throw new Error(`configuration.ts needs a title for "${prefix}"`);
  for (const [prefix, title] of Object.entries(titles)) {
    if (prefix === "meitrex.agent") continue;
    const variables = groups.get(prefix);
    if (!variables) throw new Error(`There are no properties below "${prefix}" any more, see configuration.ts`);
    text += `\n### ${title}\n\n${variableTable(variables)}\n`;
  }
  text += `\n## Build agent\n\n${variableTable(groups.get("meitrex.agent")!)}\n`;
  text += `\n## Document processing\n\n${fromReadme("services/docproc", docprocVariables())}\n`;
  text += `\n## Web application\n\n${fromReadme("frontend", frontendVariables())}\n`;
  text += `\n## Docker Compose\n\nVariables in \`deploy/compose/.env\`:\n\n\`\`\`ini\n${read("deploy/compose/.env.example").trim()}\n\`\`\`\n`;
  return new Map([["reference/environment.md", text]]);
}

const variableTable = (variables: Variable[]) =>
  table(["Variable", "Default", "Meaning"], variables.map((it) => [code(it.name), it.default && code(it.default), cell(it.meaning)]));

/** Classes with @ConfigurationProperties, properties that are read by name, and the variables of application.yaml. */
function coreVariables() {
  const groups = new Map<string, Variable[]>();
  const byName = new Set<string>();
  const add = (property: string, variable: Omit<Variable, "name">, name = variableName(property)) => {
    const prefix = property.startsWith("spring.") ? "spring" : property.split(".").slice(0, 2).join(".");
    const group = groups.get(prefix) ?? [];
    groups.set(prefix, group);
    const known = group.find((it) => it.name === name || it.name === variableName(property));
    if (!known) group.push({ name, ...variable });
    else Object.assign(known, { name, meaning: known.meaning || variable.meaning, default: variable.default || known.default });
  };

  for (const path of find("backend/{modules/*,platform,build-agent}/src/main/**/*.kt")) {
    const source = read(path);
    for (const [all, prefix] of source.matchAll(/@ConfigurationProperties\("([\w.-]+)"\)\s+(?:data )?class \w+/g)) {
      const at = source.indexOf(all);
      const classes = classesIn(source.slice(at));
      for (const it of properties(prefix, classes[0], classesIn(classes[0].body))) add(it.property, it, it.isMap ? `${it.property}[…]` : undefined);
    }
    for (const match of source.matchAll(/\\\$\{(meitrex\.[\w.-]+):([^}]*)\}/g)) {
      add(match[1], { default: match[2].replace(/^PT(\d+)([SMH])$/, (_, n, unit) => n + unit.toLowerCase()), meaning: meanings[match[1]] ?? "" });
      byName.add(match[1]);
    }
  }
  const gone = Object.keys(meanings).filter((it) => !byName.has(it));
  if (gone.length) throw new Error(`configuration.ts explains properties that nobody reads: ${gone.join(", ")}`);
  for (const it of applicationYaml()) add(it.property, it, it.name);
  return groups;
}

type Property = Omit<Variable, "name"> & { property: string; isMap?: boolean };

const kebab = (name: string) => name.replace(/[A-Z]/g, (c) => `-${c.toLowerCase()}`);

function properties(prefix: string, type: KotlinClass, nested: KotlinClass[]): Property[] {
  return type.parameters.flatMap((it) => {
    const property = `${prefix}.${kebab(it.name)}`;
    const inner = nested.find(({ name }) => name === it.type);
    if (inner) return properties(property, inner, nested);
    // comments name other parameters as Kotlin does
    const meaning = it.doc.replace(/`(\w+)`/g, (all, name) => (type.parameters.some((other) => other.name === name) ? code(variableName(`${prefix}.${kebab(name)}`)) : all));
    return [{ property, default: defaultValue(it.default), meaning, isMap: it.type.startsWith("Map<") }];
  });
}

const variableName = (property: string) => property.replace(/[.-]/g, "_").toUpperCase();

function defaultValue(kotlin = ""): string {
  const duration = /^Duration\.of(Second|Minute|Hour|Day)s\((\d+)\)$/.exec(kotlin);
  if (duration) return duration[2] + duration[1][0].toLowerCase();
  const megabytes = /^DataSize\.ofMegabytes\((\d+)\)$/.exec(kotlin);
  if (megabytes) return `${megabytes[1]}MB`;
  if (/^(""|null|empty(List|Map)\(\))$/.test(kotlin)) return "";
  if (/^\w+\.[A-Z_]+$/.test(kotlin)) return kotlin.split(".")[1].toLowerCase();
  if (kotlin === "InetAddress.getLocalHost().hostName") return "name of the host";
  return /^(?:URI|Path\.of)?\(?"([^"]*)"\)?$/.exec(kotlin)?.[1] ?? (/^[\d_]+$|^(true|false)$/.test(kotlin) ? kotlin : "");
}

function applicationYaml() {
  const variables: (Variable & { property: string })[] = [];
  const path: { indent: number; key: string }[] = [];
  let comment: string[] = [];
  for (const line of read("backend/app/src/main/resources/application.yaml").split("\n")) {
    const [, indent, note, key, value] = /^( *)(?:# ?(.*)|([\w.-]+):\s*(.*))$/.exec(line) ?? [];
    if (note !== undefined) comment.push(note);
    if (key) {
      while (path.length && path.at(-1)!.indent >= indent.length) path.pop();
      path.push({ indent: indent.length, key });
      const variable = /^\$\{([A-Z_]+):(.*)\}$/.exec(value);
      if (variable) {
        const property = path.map((it) => it.key).join(".");
        variables.push({ property, name: variable[1], default: variable[2].includes("${") ? "" : variable[2], meaning: comment.join(" ") });
      }
    }
    if (note === undefined) comment = [];
  }
  return variables;
}

/** The section "Configuration" of a README, which has to name every variable of the code. */
function fromReadme(folder: string, variables: string[]) {
  const section = /\n## Configuration\n([\s\S]*?)(?=\n## |$)/.exec(read(`${folder}/README.md`))?.[1];
  if (!section) throw new Error(`${folder}/README.md has no section "Configuration"`);
  const missing = variables.filter((name) => !section.includes(name));
  if (missing.length) throw new Error(`${folder}/README.md doesn't explain ${missing.join(", ")}`);
  if (!variables.length) throw new Error(`No variables found in ${folder}`);
  return section.trim();
}

const docprocVariables = () =>
  [...read("services/docproc/src/meitrex_docproc/settings.py").matchAll(/^    (\w+): /gm)].map((match) => `DOCPROC_${match[1].toUpperCase()}`);

const frontendVariables = () => [...new Set(read("frontend/docker/start.sh").match(/MEITREX_[A-Z_]+(?=:-)/g) ?? [])];
