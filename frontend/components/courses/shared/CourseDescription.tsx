import { Button } from "@mui/material";
import { useState } from "react";

const SHORT = 200;

/** The description of a course; long ones start with a few lines. */
export function CourseDescription({ text }: { text: string }) {
  const [isOpen, setIsOpen] = useState(false);
  if (!text.trim()) return null;
  const isLong = text.length > SHORT || text.split("\n").length > 2;

  return (
    <div className="mb-4">
      <p
        className={`max-w-prose wrap-anywhere whitespace-pre-line text-fg-muted ${
          isLong && !isOpen ? "line-clamp-2" : ""
        }`}
      >
        {text}
      </p>
      {isLong && (
        <Button
          aria-expanded={isOpen}
          onClick={() => setIsOpen(!isOpen)}
          sx={{ ml: -1.5 }}
        >
          {isOpen ? "Show less" : "Show more"}
        </Button>
      )}
    </div>
  );
}
