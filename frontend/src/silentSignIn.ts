import { UserManager } from "oidc-client-ts";

// The hidden frame in which SessionManager signs in again ends here, and hands
// the answer in its address to the page around it.
void new UserManager({
  authority: "",
  client_id: "",
  redirect_uri: "",
  automaticSilentRenew: false,
}).signinSilentCallback();
