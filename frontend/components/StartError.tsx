import { ErrorState } from "@/components/ui/ErrorState";
import { theme } from "@/src/theme";
import { ThemeProvider } from "@mui/material/styles";

/** For errors outside of the shell, when there is no page to show them on. */
export function StartError({ error }: { error: Error }) {
  return (
    <ThemeProvider theme={theme}>
      <div className="p-4">
        <ErrorState
          title="MEITREX could not be started"
          message={error.message}
          onRetry={() => window.location.reload()}
        />
      </div>
    </ThemeProvider>
  );
}
