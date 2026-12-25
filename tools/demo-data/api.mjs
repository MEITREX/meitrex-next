const GRAPHQL_URL = process.env.MEITREX_GRAPHQL_URL ?? "http://localhost:8080/graphql";
const OIDC_AUTHORITY = process.env.MEITREX_OIDC_AUTHORITY ?? "http://localhost:9009/realms/meitrex";
const PASSWORD = process.env.MEITREX_DEMO_PASSWORD ?? "meitrex-demo";
/** Tokens live for five minutes. */
const TOKEN_AGE = 4 * 60 * 1000;

async function request(url, options, what) {
  const response = await fetch(url, options).catch((error) => {
    throw new Error(`${what}: ${new URL(url).origin} cannot be reached (${error.cause?.code ?? error.message}). Is the system running?`);
  });
  if (!response.ok) throw new Error(`${what}: HTTP ${response.status} ${(await response.text()).slice(0, 500)}`);
  return response;
}

export class User {
  static #known = new Map();

  static async named(name) {
    if (!this.#known.has(name)) {
      const user = new User();
      user.name = name;
      user.id = (await user.run("{ currentUserInfo { id } }")).currentUserInfo.id;
      this.#known.set(name, user);
    }
    return this.#known.get(name);
  }

  async #currentToken() {
    if (!this.token || Date.now() - this.signedInAt > TOKEN_AGE) {
      const body = new URLSearchParams({ grant_type: "password", client_id: "frontend", scope: "openid", username: this.name, password: PASSWORD });
      const response = await request(`${OIDC_AUTHORITY}/protocol/openid-connect/token`, { method: "POST", body }, `Signing in as ${this.name}`);
      this.token = (await response.json()).access_token;
      this.signedInAt = Date.now();
    }
    return this.token;
  }

  async run(query, variables = {}) {
    const options = {
      method: "POST",
      headers: { "Content-Type": "application/json", Authorization: `Bearer ${await this.#currentToken()}` },
      body: JSON.stringify({ query, variables }),
    };
    const { data, errors } = await (await request(GRAPHQL_URL, options, "GraphQL request")).json();
    if (errors) {
      const message = errors.map((error) => error.message).join("; ");
      throw new Error(`${this.name}: ${message}\nin ${query.trim()}\nwith ${JSON.stringify(variables)}`);
    }
    return data;
  }

  /** Transfers a file as a browser does: directly to the store. */
  async upload(url, content, contentType) {
    await request(url, { method: "PUT", headers: { "Content-Type": contentType }, body: content }, "Upload");
  }

  async memberships() {
    return (await this.run("{ currentUserInfo { courseMemberships { role course { id title } } } }")).currentUserInfo.courseMemberships;
  }
}

/** Repeats [check] until it gives something, for what the server does in the background. Undefined if that takes too long. */
export async function eventually(seconds, check) {
  const end = Date.now() + seconds * 1000;
  for (;;) {
    const result = await check();
    if (result) return result;
    if (Date.now() > end) return undefined;
    await new Promise((resolve) => setTimeout(resolve, 300));
  }
}

export const daysFromNow = (days) => new Date(Date.now() + days * 24 * 60 * 60 * 1000).toISOString();

/** The end of that day, in the time zone of this computer, as lecturers usually set it. */
export const dueInDays = (days) => new Date(new Date(daysFromNow(days)).setHours(23, 59, 0, 0)).toISOString();

/** Rich text as the editor of the frontend stores it. */
export const rich = (text) => [{ type: "paragraph", children: [{ text }] }];

export const byName = (elements, name) => elements.find((element) => (element.metadata?.name ?? element.name ?? element.title) === name);

const COURSE = `query($id: UUID!) { coursesByIds(ids: [$id]) { chapters { elements {
  id title
  contents { id metadata { name } isAvailableToBeWorkedOn userProgressData { lastLearnDate } }
  sections { id name stages { id } }
} } } }`;

export const chaptersOf = async (user, courseId) => (await user.run(COURSE, { id: courseId })).coursesByIds[0].chapters.elements;
export const contentsOf = async (user, courseId) => (await chaptersOf(user, courseId)).flatMap((chapter) => chapter.contents);
