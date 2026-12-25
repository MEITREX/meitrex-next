import { createTheme } from "@mui/material/styles";
import type {} from "@mui/x-date-pickers/themeAugmentation";

const phone = "@media (max-width: 599.95px)";
const belowWide = "@media (max-width: 899.95px)";

/**
 * MUI theme. All values come from the design tokens in styles/tokens.css, so
 * MUI components and Tailwind utilities always share the same look, and light
 * and dark mode switch by CSS alone.
 *
 * `nativeColor` makes MUI derive hover and alpha variants with CSS colour
 * functions, which is what allows CSS variables in the palette.
 */
export const theme = createTheme({
  cssVariables: { nativeColor: true, disableCssColorScheme: true },
  palette: {
    primary: semanticColor("primary"),
    secondary: semanticColor("secondary"),
    success: semanticColor("success"),
    warning: semanticColor("warning"),
    error: semanticColor("error"),
    info: semanticColor("info"),
    background: {
      default: "var(--mx-surface)",
      paper: "var(--mx-surface)",
    },
    text: {
      primary: "var(--mx-fg)",
      secondary: "var(--mx-fg-secondary)",
      disabled: "var(--mx-fg-disabled)",
    },
    divider: "var(--mx-divider)",
    action: {
      active: "var(--mx-action-active)",
      hover: "var(--mx-action-hover)",
      selected: "var(--mx-action-selected)",
      disabled: "var(--mx-action-disabled)",
      disabledBackground: "var(--mx-action-disabled-bg)",
    },
  },
  shape: {
    borderRadius: "var(--mx-radius-unit)",
  },
  typography: {
    fontFamily: "var(--mx-font-body)",
    h1: {
      fontSize: "2rem",
      lineHeight: 1.25,
      fontWeight: 400,
      letterSpacing: 0,
      [belowWide]: { fontSize: "1.5rem" },
    },
    h2: {
      fontSize: "1.25rem",
      lineHeight: 1.3,
      fontWeight: 500,
      letterSpacing: 0,
    },
    h3: {
      fontSize: "1.1875rem",
      lineHeight: 1.3,
      fontWeight: 500,
      letterSpacing: 0,
    },
    h4: {
      fontSize: "1.5rem",
      lineHeight: 1.25,
      fontWeight: 400,
      letterSpacing: 0,
    },
    h5: {
      fontSize: "1.1875rem",
      lineHeight: 1.3,
      fontWeight: 500,
      letterSpacing: 0,
    },
    h6: {
      fontSize: "1.0625rem",
      lineHeight: 1.35,
      fontWeight: 500,
      letterSpacing: 0,
    },
    subtitle1: { fontSize: "1rem", fontWeight: 500, letterSpacing: 0 },
    subtitle2: { fontSize: "0.9375rem", fontWeight: 500, letterSpacing: 0 },
    body1: { fontSize: "0.9375rem", lineHeight: 1.5, letterSpacing: 0 },
    body2: { fontSize: "0.875rem", lineHeight: 1.45, letterSpacing: 0 },
    caption: {
      fontSize: "0.8125rem",
      lineHeight: "1.125rem",
      letterSpacing: 0,
    },
    overline: {
      fontSize: "0.8125rem",
      lineHeight: "1.125rem",
      letterSpacing: 0,
      textTransform: "none",
    },
    button: {
      fontSize: "0.9375rem",
      fontWeight: 500,
      letterSpacing: 0,
      textTransform: "none",
    },
  },
  components: {
    MuiButtonBase: {
      styleOverrides: {
        root: {
          "&.Mui-focusVisible": {
            outline: "3px solid var(--mx-focus)",
            outlineOffset: 2,
          },
        },
      },
    },
    MuiButton: {
      defaultProps: { disableElevation: true },
      styleOverrides: {
        root: {
          borderRadius: "var(--mx-radius-control)",
          [belowWide]: { minHeight: "var(--mx-tap)" },
        },
        sizeSmall: { paddingInline: 10 },
        sizeMedium: { minHeight: "var(--mx-tap)" },
        sizeLarge: { minHeight: 48, paddingInline: 22 },
        contained: { paddingInline: 18 },
        outlined: { borderColor: "var(--mx-line-control)", paddingInline: 18 },
        text: { paddingInline: 12 },
      },
    },
    MuiIconButton: {
      styleOverrides: {
        root: {
          [belowWide]: {
            minWidth: "var(--mx-tap)",
            minHeight: "var(--mx-tap)",
          },
        },
      },
    },
    MuiToggleButton: {
      styleOverrides: {
        root: {
          borderRadius: "var(--mx-radius-control)",
          [belowWide]: { minHeight: "var(--mx-tap)" },
        },
      },
    },
    MuiOutlinedInput: {
      styleOverrides: {
        root: {
          borderRadius: "var(--mx-radius-control)",
          backgroundColor: "var(--mx-surface)",
          // Below 16px iOS zooms into the page when an input gets the focus.
          [belowWide]: { fontSize: "1rem" },
        },
        notchedOutline: { borderColor: "var(--mx-line-control)" },
      },
    },
    // The fields of the date pickers do not use the input above.
    MuiPickersOutlinedInput: {
      styleOverrides: {
        root: {
          borderRadius: "var(--mx-radius-control)",
          backgroundColor: "var(--mx-surface)",
          [belowWide]: { fontSize: "1rem" },
        },
        notchedOutline: { borderColor: "var(--mx-line-control)" },
      },
    },
    MuiInputBase: {
      styleOverrides: {
        input: {
          "&::placeholder": { color: "var(--mx-fg-subtle)", opacity: 1 },
        },
      },
    },
    MuiMenuItem: {
      styleOverrides: {
        root: { [belowWide]: { minHeight: "var(--mx-tap)" } },
      },
    },
    MuiListItemButton: {
      styleOverrides: {
        root: {
          "&.Mui-selected": {
            backgroundColor: "var(--mx-nav-active-bg)",
            color: "var(--mx-nav-active)",
          },
        },
      },
    },
    MuiCard: {
      defaultProps: { variant: "outlined" },
      styleOverrides: { root: { borderRadius: "var(--mx-radius-card)" } },
    },
    MuiPaper: {
      styleOverrides: {
        outlined: { borderColor: "var(--mx-line-strong)" },
        elevation1: { boxShadow: "var(--mx-shadow-float)" },
        elevation8: { boxShadow: "var(--mx-shadow-popover)" },
      },
    },
    MuiBackdrop: {
      styleOverrides: {
        root: {
          "&:not(.MuiBackdrop-invisible)": {
            backgroundColor: "var(--mx-overlay)",
          },
        },
      },
    },
    MuiDialog: {
      styleOverrides: {
        paper: {
          borderRadius: "var(--mx-radius-card)",
          boxShadow: "var(--mx-shadow-popover)",
          // Dialogs fill the screen on phones, except short confirmations.
          [phone]: {
            "&:not([data-compact])": {
              margin: 0,
              width: "100%",
              maxWidth: "100%",
              minWidth: 0,
              height: "100%",
              maxHeight: "100%",
              borderRadius: 0,
            },
            "&[data-compact]": { margin: 16, width: "100%" },
          },
        },
      },
    },
    MuiDialogTitle: {
      styleOverrides: {
        root: { fontSize: "1.1875rem", lineHeight: 1.3, fontWeight: 500 },
      },
    },
    MuiDialogActions: {
      styleOverrides: { root: { padding: "12px 24px 20px", gap: 4 } },
    },
    MuiPopover: {
      styleOverrides: {
        paper: {
          borderRadius: "var(--mx-radius-box)",
          maxWidth: "calc(100vw - 24px)",
        },
      },
    },
    MuiTabs: {
      styleOverrides: {
        root: { minHeight: 48 },
        indicator: { height: 3 },
      },
    },
    MuiTab: {
      styleOverrides: {
        root: { minHeight: 48, minWidth: 0, paddingInline: 16 },
      },
    },
    MuiChip: {
      styleOverrides: { root: { fontWeight: 500 } },
    },
    MuiAlert: {
      styleOverrides: { root: { borderRadius: "var(--mx-radius-control)" } },
    },
    MuiLinearProgress: {
      styleOverrides: {
        root: {
          height: 8,
          borderRadius: 4,
          backgroundColor: "var(--mx-line-strong)",
        },
        bar: { borderRadius: 4 },
      },
    },
    MuiSwitch: {
      styleOverrides: {
        // MUI's black track cannot be seen in the dark.
        track: { backgroundColor: "var(--mx-line-control)" },
      },
    },
    MuiTooltip: {
      styleOverrides: { tooltip: { fontSize: "0.8125rem" } },
    },
  },
});

function semanticColor(name: string) {
  return {
    main: `var(--mx-${name})`,
    light: `var(--mx-${name}-light)`,
    dark: `var(--mx-${name}-dark)`,
    contrastText: `var(--mx-on-${name})`,
  };
}
