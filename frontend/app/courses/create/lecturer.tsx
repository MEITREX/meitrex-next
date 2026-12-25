import type { YearDivision } from "@/__generated__/useCreateCourseMutation.graphql";
import { yearDivisionToString } from "@/components/CourseCard";
import { MultistepForm, type StepInfo } from "@/components/MultistepForm";
import { PageHeader } from "@/components/ui/PageHeader";
import {
  Alert,
  Backdrop,
  Button,
  CircularProgress,
  FormControlLabel,
  MenuItem,
  Switch,
  TextField,
} from "@mui/material";
import { DatePicker } from "@mui/x-date-pickers";
import type { Dayjs } from "dayjs";
import { Link } from "@/src/navigation";
import { useState } from "react";
import { useCreateCourse } from "./useCreateCourse";

const MAX_CHAPTERS = 100;

const yearDivisions = Object.keys(yearDivisionToString).filter(
  (division) => division !== "%future added value",
) as YearDivision[];

export default function NewCourse() {
  const [title, setTitle] = useState("");
  const [description, setDescription] = useState("");
  const [chapterCount, setChapterCount] = useState("12");
  const [startDate, setStartDate] = useState<Dayjs | null>(null);
  const [endDate, setEndDate] = useState<Dayjs | null>(null);
  const [yearDivision, setYearDivision] =
    useState<YearDivision>("FIRST_SEMESTER");
  const [isPublished, setPublished] = useState(true);

  const { create, isPending, error, clearError, incompleteCourseId } =
    useCreateCourse();

  const chapters = Number(chapterCount);
  const isChapterCountValid =
    /^\d+$/.test(chapterCount) && chapters <= MAX_CHAPTERS;
  const areDatesValid =
    startDate?.isValid() && endDate?.isValid() && startDate.isBefore(endDate);

  const steps: StepInfo[] = [
    {
      label: "Course details",
      canContinue: title.trim() !== "" && isChapterCountValid,
      content: (
        <div className="flex w-full max-w-md flex-col gap-4">
          <TextField
            required
            label="Title"
            value={title}
            onChange={(event) => setTitle(event.target.value)}
            slotProps={{ htmlInput: { maxLength: 255 } }}
          />
          <TextField
            multiline
            minRows={2}
            label="Description"
            value={description}
            onChange={(event) => setDescription(event.target.value)}
            slotProps={{ htmlInput: { maxLength: 3000 } }}
          />
          <TextField
            required
            label="Number of chapters"
            value={chapterCount}
            onChange={(event) => setChapterCount(event.target.value.trim())}
            error={!isChapterCountValid}
            helperText={
              isChapterCountValid
                ? "You can add, rename and delete chapters later."
                : `Enter a number from 0 to ${MAX_CHAPTERS}.`
            }
            slotProps={{ htmlInput: { inputMode: "numeric" } }}
          />
        </div>
      ),
    },
    {
      label: "Start and end",
      canContinue: Boolean(areDatesValid),
      content: (
        <div className="flex w-full max-w-md flex-col gap-4">
          <DatePicker
            label="Start date"
            value={startDate}
            maxDate={endDate ?? undefined}
            onChange={setStartDate}
            slotProps={{ textField: { required: true } }}
          />
          <DatePicker
            label="End date"
            value={endDate}
            minDate={startDate ?? undefined}
            referenceDate={startDate ?? undefined}
            onChange={setEndDate}
            slotProps={{ textField: { required: true } }}
          />
          <TextField
            select
            label="Term"
            value={yearDivision}
            onChange={(event) =>
              setYearDivision(event.target.value as YearDivision)
            }
          >
            {yearDivisions.map((division) => (
              <MenuItem key={division} value={division}>
                {yearDivisionToString[division]}
              </MenuItem>
            ))}
          </TextField>
        </div>
      ),
    },
    {
      label: "Confirm",
      canContinue: !isPending && !incompleteCourseId,
      content: (
        <>
          <dl className="grid w-full max-w-2xl grid-cols-1 gap-x-6 sm:grid-cols-[max-content_1fr] sm:gap-y-2">
            <Detail label="Title" value={title} />
            <Detail label="Description" value={description || "None"} />
            <Detail label="Chapters" value={chapterCount} />
            <Detail label="Start" value={startDate?.format("D MMMM YYYY")} />
            <Detail label="End" value={endDate?.format("D MMMM YYYY")} />
            <Detail label="Term" value={yearDivisionToString[yearDivision]} />
          </dl>
          <FormControlLabel
            label="Publish the course, so that students can find it"
            control={
              <Switch
                checked={isPublished}
                onChange={(_, checked) => setPublished(checked)}
              />
            }
          />
        </>
      ),
    },
  ];

  function submit() {
    if (!startDate || !endDate) return;
    create(
      {
        title: title.trim(),
        description,
        startDate: startDate.startOf("day").toISOString(),
        // The last day still belongs to the course.
        endDate: endDate.endOf("day").toISOString(),
        startYear: startDate.year(),
        yearDivision,
        published: isPublished,
      },
      chapters,
    );
  }

  return (
    <main>
      <PageHeader
        title="Create course"
        back={{ href: "/courses", label: "Courses" }}
      />
      {error && (
        <Alert
          severity="error"
          onClose={incompleteCourseId ? undefined : clearError}
          sx={{ mb: 2 }}
          action={
            incompleteCourseId && (
              <Button
                component={Link}
                href={`/courses/${incompleteCourseId}`}
                color="inherit"
              >
                Open course
              </Button>
            )
          }
        >
          {incompleteCourseId &&
            "The course exists now, but not all chapters could be created. "}
          {error}
        </Alert>
      )}
      <MultistepForm
        submitLabel="Create course"
        steps={steps}
        onSubmit={submit}
      />
      <Backdrop open={isPending} sx={{ zIndex: "modal" }}>
        <CircularProgress aria-label="Creating the course" />
      </Backdrop>
    </main>
  );
}

function Detail({ label, value }: { label: string; value?: string }) {
  return (
    <>
      <dt className="text-fg-muted">{label}</dt>
      <dd className="min-w-0 wrap-anywhere max-sm:mb-2">{value ?? "–"}</dd>
    </>
  );
}
