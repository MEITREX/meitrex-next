import logo from "@/assets/logo.svg";
import { Link } from "@/src/navigation";

export function Brand({ size = "large" }: { size?: "small" | "large" }) {
  return (
    <Link
      href="/"
      aria-label="MEITREX, dashboard"
      className={`flex w-fit items-center text-brand font-brand font-bold rounded-control ${
        size === "small" ? "gap-2 text-[22px]" : "mx-auto gap-3 text-[32px]"
      }`}
    >
      <img
        src={logo}
        alt=""
        className={size === "small" ? "h-8 w-auto" : "h-12 w-auto"}
      />
      <span className="leading-tight">MEITREX</span>
    </Link>
  );
}
