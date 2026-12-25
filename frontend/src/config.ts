/**
 * Settings that depend on the deployment. The container writes them from its
 * environment into /config.json when it starts (docker/start.sh), so one image
 * can be used for every installation.
 */
export type AppConfig = {
  /** GraphQL endpoint; absolute, or a path on the origin serving the app. */
  graphqlUrl: string;
  /** Endpoint for GraphQL subscriptions; graphqlUrl + "-ws" if not set. */
  graphqlWsUrl?: string;
  /** OIDC issuer, e.g. https://example.org/keycloak/realms/meitrex */
  oidcAuthority: string;
  oidcClientId: string;
  /** Where the OIDC provider returns to; the current origin if not set. */
  oidcRedirectUrl?: string;
};

let current: AppConfig | undefined;

/** Has to be finished before the app is rendered. */
export async function loadConfig() {
  const response = await fetch("/config.json");
  if (!response.ok) {
    throw new Error(
      `The settings could not be loaded (status ${response.status}).`,
    );
  }
  current = await response.json();
}

export function getConfig(): AppConfig {
  if (!current) {
    throw new Error("Configuration was read before it was loaded");
  }
  return current;
}

export function getOidcRedirectUrl(): string {
  return getConfig().oidcRedirectUrl ?? window.location.origin;
}

export function getGraphqlWsUrl(): string {
  const { graphqlUrl, graphqlWsUrl } = getConfig();
  const url = new URL(graphqlWsUrl ?? `${graphqlUrl}-ws`, window.location.href);
  url.protocol = url.protocol.replace(/^http/, "ws");
  return url.toString();
}
