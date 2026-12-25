// Stand-in for a language model with an OpenAI-compatible API, so that the tutor can be developed without key or network.
// It understands nothing. It calls the search tool once, then quotes what the search found, with citations.
import { createServer } from "node:http";
import { pathToFileURL } from "node:url";

const DIMENSIONS = 256;
const MODELS = ["chat", "embedding"];
/** So that a streamed answer grows visibly. */
const MILLISECONDS_PER_WORD = 30;

/** Counts word beginnings, so texts with the same words are close to each other. Enough to find a page by its words. */
export function embed(text) {
  const vector = new Array(DIMENSIONS).fill(0);
  for (const word of text.toLowerCase().match(/[\p{L}\p{N}]{3,}/gu) ?? []) {
    let hash = 0;
    for (const character of word.slice(0, 6)) hash = (hash * 31 + character.codePointAt(0)) >>> 0;
    vector[hash % DIMENSIONS] += 1;
  }
  const length = Math.hypot(...vector);
  if (length === 0) vector[0] = 1;
  return vector.map((value) => value / (length || 1));
}

/** The simplest value a JSON schema allows, for calls that want structured output. */
export function valueFor(schema, depth = 0) {
  if (!schema || schema.$ref || depth > 6) return null;
  if (schema.anyOf) return valueFor(schema.anyOf[0], depth + 1);
  if (schema.enum) return schema.enum[0];
  switch ([schema.type].flat()[0]) {
    case "object":
      return Object.fromEntries(Object.entries(schema.properties ?? {}).map(([name, property]) => [name, valueFor(property, depth + 1)]));
    case "array":
      return schema.minItems ? [valueFor(schema.items, depth + 1)] : [];
    case "boolean":
      return true;
    case "integer":
    case "number":
      return schema.minimum ?? 1;
    default:
      return "Compare what each option says about the idea behind the question.";
  }
}

const textOf = (message) => (typeof message?.content === "string" ? message.content : (message?.content ?? []).map((part) => part.text ?? "").join(" "));

/** An answer from the numbered excerpts "[S3] Slides, page 4" that the search returned. */
function answerFrom(excerpts) {
  const numbers = [...new Set(excerpts.match(/\[S\d+\]/g))];
  if (!numbers.length) return "I found nothing about this in the material of the course. What exactly would you like to know?";
  const quote = excerpts.split("\n").map((line) => line.trim()).find((line) => line.length > 40 && !line.startsWith("[S")) ?? "";
  return `The material of the course covers this.

**In short:** ${quote.slice(0, 180)} ${numbers[0]}

- A first point follows from the same place ${numbers[0]}.
- A second point is made elsewhere ${numbers[Math.min(2, numbers.length - 1)]}.

\`\`\`java
int add(int a, int b) { return a + b; }
\`\`\`

Which part would you explain first in your own words?`;
}

/** What the "model" does next: call a tool, or say something. */
export function reply({ messages, tools = [], response_format: format }) {
  if (format?.json_schema) return { role: "assistant", content: JSON.stringify(valueFor(format.json_schema.schema)) };
  const search = tools.find((tool) => /search/i.test(tool.function.name))?.function;
  const last = messages.at(-1);
  if (search && last.role !== "tool") {
    const question = textOf(messages.findLast((message) => message.role === "user"));
    const { properties, required = [] } = search.parameters;
    const given = Object.fromEntries(required.map((name) => [name, properties[name].type === "string" ? question : valueFor(properties[name])]));
    return { role: "assistant", content: null, tool_calls: [{ id: `call_${Date.now()}`, type: "function", function: { name: search.name, arguments: JSON.stringify(given) } }] };
  }
  return { role: "assistant", content: answerFrom(textOf(last)) };
}

async function chat(request, response) {
  const message = reply(request);
  const reason = message.tool_calls ? "tool_calls" : "stop";
  const base = { id: `chat_${Date.now()}`, created: Math.floor(Date.now() / 1000), model: request.model };
  const usage = { prompt_tokens: 100, completion_tokens: 50, total_tokens: 150 };
  if (!request.stream) return json(response, { ...base, object: "chat.completion", usage, choices: [{ index: 0, message, finish_reason: reason }] });

  const send = (fields) => response.write(`data: ${JSON.stringify({ ...base, object: "chat.completion.chunk", ...fields })}\n\n`);
  const delta = (change, finish_reason = null) => send({ choices: [{ index: 0, delta: change, finish_reason }] });
  response.writeHead(200, { "Content-Type": "text/event-stream" });
  if (message.tool_calls) delta({ role: "assistant", tool_calls: message.tool_calls.map((call, index) => ({ index, ...call })) });
  for (const word of message.content?.match(/\s*\S+/g) ?? []) {
    delta({ content: word });
    await new Promise((resolve) => setTimeout(resolve, MILLISECONDS_PER_WORD));
  }
  delta({}, reason);
  send({ choices: [], usage });
  response.end("data: [DONE]\n\n");
}

function embeddings({ input, model, encoding_format: format }, response) {
  const encode = (vector) => (format === "base64" ? Buffer.from(new Float32Array(vector).buffer).toString("base64") : vector);
  const data = [input].flat().map((text, index) => ({ object: "embedding", index, embedding: encode(embed(text)) }));
  json(response, { object: "list", model, data, usage: { prompt_tokens: 1, total_tokens: 1 } });
}

function json(response, body, status = 200) {
  response.writeHead(status, { "Content-Type": "application/json" }).end(JSON.stringify(body));
}

export const createModelServer = () =>
  createServer(async (request, response) => {
    try {
      const body = JSON.parse((await request.toArray()).join("") || "{}");
      if (request.url.endsWith("/models")) json(response, { object: "list", data: MODELS.map((id) => ({ id, object: "model", created: 0, owned_by: "meitrex" })) });
      else if (request.url.endsWith("/embeddings")) embeddings(body, response);
      else if (request.url.endsWith("/chat/completions")) await chat(body, response);
      else json(response, { error: { message: `The stand-in does not know ${request.url}` } }, 404);
    } catch (error) {
      console.error(error);
      if (!response.headersSent) json(response, { error: { message: error.message } }, 500);
      else response.end();
    }
  });

if (import.meta.url === pathToFileURL(process.argv[1]).href) {
  const port = Number(process.env.MODEL_PORT ?? 4010);
  createModelServer().listen(port, "127.0.0.1", () => console.log(`Stand-in for a language model: http://localhost:${port}/v1`));
}
