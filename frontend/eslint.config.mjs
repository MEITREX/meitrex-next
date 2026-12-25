import prettier from "eslint-config-prettier/flat";
import jsxA11y from "eslint-plugin-jsx-a11y";
import react from "eslint-plugin-react";
import reactHooks from "eslint-plugin-react-hooks";
import { defineConfig, globalIgnores } from "eslint/config";
import typescript from "typescript-eslint";

export default defineConfig([
  {
    files: ["**/*.{js,cjs,mjs,ts,tsx}"],
    extends: [
      react.configs.flat.recommended,
      react.configs.flat["jsx-runtime"],
      reactHooks.configs.flat.recommended,
    ],
    plugins: { "jsx-a11y": jsxA11y },
    languageOptions: { parser: typescript.parser },
    settings: { react: { version: "detect" } },
    rules: {
      // TypeScript checks these.
      "react/prop-types": "off",
      "react/no-unknown-property": "off",

      "jsx-a11y/alt-text": "error",
      "jsx-a11y/aria-props": "error",
      "jsx-a11y/aria-proptypes": "error",
      "jsx-a11y/aria-unsupported-elements": "error",
      "jsx-a11y/role-has-required-aria-props": "error",
      "jsx-a11y/role-supports-aria-props": "error",

      "no-restricted-imports": [
        "error",
        {
          paths: [
            // The bundle contains only the functions that are imported, and a
            // chain does not import the ones it calls.
            { name: "lodash-es", importNames: ["chain"] },
            { name: "lodash", message: "Use lodash-es instead." },
            {
              name: "react-router",
              message: "Use @/src/navigation instead.",
            },
            // cannot handle CSS variables; use theme.alpha() and friends
            ...["@mui/material", "@mui/material/styles"].map((name) => ({
              name,
              importNames: ["alpha", "darken", "lighten"],
            })),
          ],
        },
      ],
      // Advice for code compiled by the React Compiler, which is not enabled.
      // The older components still have about 60 findings.
      "react-hooks/set-state-in-effect": "warn",
      "react-hooks/purity": "warn",
      "react-hooks/preserve-manual-memoization": "warn",
      "react-hooks/refs": "warn",
      "react-hooks/error-boundaries": "warn",
    },
  },
  {
    files: [
      "src/navigation/**",
      "src/main.tsx",
      "src/routes.tsx",
      "components/RouteError.tsx",
    ],
    rules: { "no-restricted-imports": "off" },
  },
  prettier,
  globalIgnores(["dist/**", "__generated__/**", "public/**"]),
]);
