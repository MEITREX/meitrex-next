import "@fontsource/roboto/latin-400.css";
import "@fontsource/roboto/latin-500.css";
import "@fontsource/roboto/latin-700.css";
import "@fontsource/roboto-mono/latin-400.css";
import "@fontsource-variable/quicksand/index.css";
import type { Theme } from "vitepress";
import DefaultTheme from "vitepress/theme-without-fonts";
import "../../../frontend/styles/tokens.css";
import "./diagrams.css";
import "./style.css";

export default DefaultTheme satisfies Theme;
