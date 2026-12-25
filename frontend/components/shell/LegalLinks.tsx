import { Link } from "@/src/navigation";

export function LegalLinks({ className = "" }: { className?: string }) {
  return (
    <div className={`flex gap-2 text-[13px] text-fg-muted ${className}`}>
      <Link
        href="/privacy"
        className="flex items-center rounded-control px-2 py-1 hover:underline max-wide:min-h-tap"
      >
        Privacy policy
      </Link>
      <Link
        href="/imprint"
        className="flex items-center rounded-control px-2 py-1 hover:underline max-wide:min-h-tap"
      >
        Imprint
      </Link>
    </div>
  );
}
