import React, { Suspense, useEffect, useRef, useState } from "react";

import { ClientToaster } from "@/components/ClientToaster";
import { Shell } from "@/components/shell/Shell";
import { useSignOutDeletedUser } from "@/components/shell/useSignOut";
import { AccountDeleted } from "@/components/user-deletion/AccountDeleted";
import CurrencyHydrator from "@/components/currency/CurrencyHydrator";
import TutorWidget from "@/components/tutor/TutorWidget";
import { createRelayEnvironment } from "@/src/RelayEnvironment";
import { PageView, PageViewProvider, usePageView } from "@/src/currentView";
import useBus from "@/src/bus";
import {
  clearFarewell,
  isDeletingOwnAccount,
  readFarewell,
  setFarewell,
} from "@/src/farewell";
import { type Router, toAppPath, useRouter } from "@/src/navigation";
import {
  clearTabStorage,
  getSessionManager,
  onSignOutElsewhere,
} from "@/src/session";
import { theme } from "@/src/theme";
import { useAccessToken } from "@/src/useAccessToken";
import { ConfirmationProvider } from "@/src/useConfirmation";
import { Alert, Button, Snackbar } from "@mui/material";
import { ThemeProvider } from "@mui/material/styles";
import { LocalizationProvider } from "@mui/x-date-pickers";
import { AdapterDayjs } from "@mui/x-date-pickers/AdapterDayjs";
import dayjs from "dayjs";
// Day before month in date fields, as in all other dates of the app.
import "dayjs/locale/en-gb";
import isBetween from "dayjs/plugin/isBetween";
import {
  type AuthContextProps,
  AuthProvider,
  type AuthProviderProps,
  hasAuthParams,
  useAuth,
} from "react-oidc-context";
import { RelayEnvironmentProvider } from "react-relay";
import { CurrencyProvider } from "@/app/contexts/CurrencyContext";
import { ErrorState } from "@/components/ui/ErrorState";
import { LoadingState } from "@/components/ui/LoadingState";

dayjs.extend(isBetween);

function InnerLayout({ children }: { children: React.ReactNode }) {
  const [pageView] = usePageView();
  return (
    <>
      <Shell>{children}</Shell>
      {pageView === PageView.Student && (
        <Suspense fallback={null}>
          <TutorWidget />
        </Suspense>
      )}
    </>
  );
}

function oidcConfig(router: Router): AuthProviderProps {
  return {
    userManager: getSessionManager(),
    // Also removes the code of the sign-in from the address. The state is the
    // address the app was opened with, so it can be anything.
    onSigninCallback: (user) =>
      router.replace(toAppPath(String(user?.state ?? "/")) ?? "/"),
  };
}

/** Signs in and comes back to the page that is open now. */
function signIn(auth: AuthContextProps) {
  const { pathname, search, hash } = window.location;
  return auth.signinRedirect({
    state: hasAuthParams() ? "/" : pathname + search + hash,
    // "Back" must not lead to the sign-in page.
    redirectMethod: "replace",
  });
}

/** Everything that all pages share. Pages are rendered as `children`. */
export function AppShell({ children }: { children: React.ReactNode }) {
  const router = useRouter();
  const [config] = useState(() => oidcConfig(router));

  return (
    <ThemeProvider theme={theme}>
      <AuthProvider {...config}>
        <LocalizationProvider dateAdapter={AdapterDayjs} adapterLocale="en-gb">
          <SigninContent>
            <PageViewProvider>
              <InnerLayout>{children}</InnerLayout>
            </PageViewProvider>
          </SigninContent>
        </LocalizationProvider>
      </AuthProvider>
    </ThemeProvider>
  );
}

function SigninContent({ children }: { children: React.ReactNode }) {
  const auth = useAuth();
  const farewell = readFarewell();

  // Every tab has its own tokens, so signing out does not reach the others.
  const { removeUser } = auth;
  useEffect(
    () =>
      onSignOutElsewhere(() => {
        clearTabStorage();
        setFarewell("signedOutElsewhere");
        void removeUser();
      }),
    [removeUser],
  );

  // automatically sign-in
  useEffect(() => {
    if (
      !hasAuthParams() &&
      !auth.isAuthenticated &&
      !auth.activeNavigator &&
      !auth.isLoading &&
      !auth.error &&
      !farewell
    ) {
      void signIn(auth);
    }
  }, [auth, farewell]);

  if (auth.activeNavigator === "signoutRedirect") {
    return <LoadingState label="Signing you out" />;
  }

  // Comes before the loading and error states: those also occur while the token
  // is renewed, and unmounting the page would lose what the user has typed.
  if (auth.isAuthenticated) {
    return <Session>{children}</Session>;
  }

  if (farewell && !auth.isLoading) {
    return (
      <AccountDeleted
        farewell={farewell}
        onSignIn={() => {
          clearFarewell();
          void signIn(auth);
        }}
      />
    );
  }

  if (auth.error) {
    return (
      <div className="p-4">
        <ErrorState
          title="Signing in failed"
          message={auth.error.message}
          onRetry={() => signIn(auth)}
        />
      </div>
    );
  }

  return <LoadingState label="Signing you in" />;
}

/** Everything that needs a signed-in user. */
function Session({ children }: { children: React.ReactNode }) {
  const getToken = useAccessToken();
  const [environment] = useState(() => createRelayEnvironment(getToken));

  return (
    <RelayEnvironmentProvider environment={environment}>
      <ConfirmationProvider>
        <CurrencyProvider>
          <ClientToaster />
          <SessionExpiredNotice />
          <AccountDeletedWatcher />
          {/*
            Queries below suspend. Without a boundary here React would drop
            everything above, sign-in and Relay environment included, and send
            every query again.
          */}
          <Suspense fallback={null}>
            <CurrencyHydrator />
          </Suspense>
          <Suspense fallback={<LoadingState />}>{children}</Suspense>
        </CurrencyProvider>
      </ConfirmationProvider>
    </RelayEnvironmentProvider>
  );
}

/** Signs out as soon as any request is refused because the account is gone. */
function AccountDeletedWatcher() {
  const signOut = useSignOutDeletedUser();
  // Several requests at once get the same answer.
  const isDone = useRef(false);
  useBus("accountDeleted", () => {
    if (isDone.current || isDeletingOwnAccount()) return;
    isDone.current = true;
    signOut("deletedByOthers");
  });
  return null;
}

function SessionExpiredNotice() {
  const auth = useAuth();

  return (
    <Snackbar
      open={Boolean(auth.error && auth.user?.expired)}
      anchorOrigin={{ vertical: "top", horizontal: "center" }}
    >
      <Alert
        severity="warning"
        action={
          <Button color="inherit" onClick={() => signIn(auth)}>
            Sign in again
          </Button>
        }
      >
        Your session has ended.
      </Alert>
    </Snackbar>
  );
}
