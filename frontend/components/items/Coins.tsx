/** An amount of coins with the coin icon, and with the word if there is room. */
export function Coins({
  amount,
  withWord = false,
  size = 18,
}: {
  amount: number;
  withWord?: boolean;
  size?: number;
}) {
  return (
    <span className="inline-flex items-center gap-1.5 whitespace-nowrap">
      {amount.toLocaleString("en")}
      {withWord && " coins"}
      <img
        src="/lottery/coins.webp"
        alt={withWord ? "" : "coins"}
        width={size}
        height={size}
      />
    </span>
  );
}
