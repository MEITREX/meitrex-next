import type { EditCourseModalDeleteMutation } from "@/__generated__/EditCourseModalDeleteMutation.graphql";
import type {
  EditCourseModalFragment$key,
  YearDivision,
} from "@/__generated__/EditCourseModalFragment.graphql";
import type { EditCourseModalMutation } from "@/__generated__/EditCourseModalMutation.graphql";
import { errorText } from "@/src/request";
import { yearDivisionToString } from "@/components/CourseCard";
import { ConfirmationDialog } from "@/components/dialogs/ConfirmationDialog";
import { AppDialog } from "@/components/ui/AppDialog";
import {
  Alert,
  Button,
  FormControlLabel,
  MenuItem,
  Switch,
  TextField,
} from "@mui/material";
import { DatePicker } from "@mui/x-date-pickers";
import dayjs, { type Dayjs } from "dayjs";
import { useRouter } from "@/src/navigation";
import { useState } from "react";
import { graphql, useFragment, useMutation } from "react-relay";
import { Form, FormSection } from "./Form";

const yearDivisions = Object.keys(yearDivisionToString).filter(
  (division) => division !== "%future added value",
) as YearDivision[];

export function EditCourseModal({
  _course,
  open,
  onClose,
}: {
  open: boolean;
  onClose: () => void;
  _course: EditCourseModalFragment$key;
}) {
  const router = useRouter();
  const course = useFragment(
    graphql`
      fragment EditCourseModalFragment on Course {
        id
        title
        description
        startDate
        endDate
        published
        startYear
        yearDivision
      }
    `,
    _course,
  );
  const [updateCourse, isUpdating] = useMutation<EditCourseModalMutation>(
    graphql`
      mutation EditCourseModalMutation($course: UpdateCourseInput!) {
        updateCourse(input: $course) {
          id
          ...EditCourseModalFragment
        }
      }
    `,
  );
  const [deleteCourse, isDeleting] = useMutation<EditCourseModalDeleteMutation>(
    graphql`
      mutation EditCourseModalDeleteMutation($id: UUID!) {
        deleteCourse(id: $id)
      }
    `,
  );

  const [title, setTitle] = useState(course.title);
  const [description, setDescription] = useState(course.description);
  const [startDate, setStartDate] = useState<Dayjs | null>(
    dayjs(course.startDate),
  );
  const [endDate, setEndDate] = useState<Dayjs | null>(dayjs(course.endDate));
  const [yearDivision, setYearDivision] = useState(course.yearDivision);
  const [published, setPublished] = useState(course.published);
  const [asksForDeletion, setAsksForDeletion] = useState(false);
  const [error, setError] = useState<Error | null>(null);

  const hasStart = startDate?.isValid() ?? false;
  const hasEnd = endDate?.isValid() ?? false;
  const isOrdered = !hasStart || !hasEnd || startDate!.isBefore(endDate);
  const valid = title.trim() !== "" && hasStart && hasEnd && isOrdered;
  const isBusy = isUpdating || isDeleting;

  function handleSubmit() {
    setError(null);
    const startsSameDay = startDate!.isSame(course.startDate, "day");
    updateCourse({
      variables: {
        course: {
          id: course.id,
          title,
          description,
          // The fields only show days. The last one still belongs to the course.
          startDate: startsSameDay
            ? course.startDate
            : startDate!.startOf("day").toISOString(),
          endDate: endDate!.isSame(course.endDate, "day")
            ? course.endDate
            : endDate!.endOf("day").toISOString(),
          published,
          // The term follows the start date; without a change it stays as it is.
          startYear: startsSameDay ? course.startYear : startDate!.year(),
          yearDivision,
        },
      },
      onError: setError,
      onCompleted: onClose,
    });
  }

  function handleDelete() {
    setAsksForDeletion(false);
    setError(null);
    deleteCourse({
      variables: { id: course.id },
      onError: setError,
      onCompleted: () => router.push("/courses"),
      // Lists of courses are loaded again when they are shown.
      updater: (store) => store.invalidateStore(),
    });
  }

  return (
    <>
      <AppDialog
        open={open}
        title="Edit course"
        onClose={onClose}
        size="md"
        actions={
          <>
            <Button
              color="error"
              disabled={isBusy}
              onClick={() => setAsksForDeletion(true)}
            >
              Delete
            </Button>
            <div className="grow" />
            <Button disabled={isBusy} onClick={onClose}>
              Cancel
            </Button>
            <Button
              variant="contained"
              disabled={!valid || isDeleting}
              loading={isUpdating}
              onClick={handleSubmit}
            >
              Save
            </Button>
          </>
        }
      >
        {error && (
          <Alert severity="error" sx={{ mb: 2 }} onClose={() => setError(null)}>
            {errorText(error)}
          </Alert>
        )}
        <Form>
          <FormSection title="Course details">
            <TextField
              className="w-full sm:w-96"
              label="Title"
              value={title}
              error={title.trim() === ""}
              onChange={(event) => setTitle(event.target.value)}
              required
            />
            <TextField
              className="w-full sm:w-96"
              label="Description"
              value={description}
              onChange={(event) => setDescription(event.target.value)}
              multiline
            />
          </FormSection>
          <FormSection
            title="Start and end"
            subtitle="Students can only open the course between these dates"
          >
            <DatePicker
              label="Start date"
              value={startDate}
              maxDate={endDate ?? undefined}
              onChange={setStartDate}
              slotProps={{
                textField: {
                  className: "w-full sm:w-96",
                  required: true,
                  error: !hasStart,
                },
              }}
            />
            <DatePicker
              label="End date"
              value={endDate}
              minDate={startDate ?? undefined}
              referenceDate={startDate ?? undefined}
              onChange={setEndDate}
              slotProps={{
                textField: {
                  className: "w-full sm:w-96",
                  required: true,
                  error: !hasEnd || !isOrdered,
                  helperText: isOrdered
                    ? undefined
                    : "Must be after the start date",
                },
              }}
            />
            <TextField
              select
              className="w-full sm:w-96"
              label="Term"
              value={yearDivision ?? ""}
              onChange={(event) =>
                setYearDivision(
                  (event.target.value || null) as typeof yearDivision,
                )
              }
            >
              <MenuItem value="">Outside of terms</MenuItem>
              {yearDivisions.map((division) => (
                <MenuItem key={division} value={division}>
                  {yearDivisionToString[division]}
                </MenuItem>
              ))}
            </TextField>
          </FormSection>
          <FormSection
            title="Visibility"
            subtitle="Students don't see the course before it is published"
          >
            <FormControlLabel
              control={
                <Switch
                  checked={published}
                  onChange={(_, checked) => setPublished(checked)}
                />
              }
              label="Published"
            />
          </FormSection>
        </Form>
      </AppDialog>
      <ConfirmationDialog
        confirmText="Delete"
        severity="error"
        open={asksForDeletion}
        title="Delete course"
        message={`Do you really want to delete the course “${course.title}” with all its contents? This can't be undone.`}
        onConfirm={handleDelete}
        onCancel={() => setAsksForDeletion(false)}
      />
    </>
  );
}
