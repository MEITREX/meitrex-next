import { RenderRichText } from "@/components/RichTextEditor";

export function QuestionText({ value, id }: { value: string; id?: string }) {
  return (
    <div id={id} className="text-base">
      <RenderRichText value={value} />
    </div>
  );
}
