import { errorText } from "@/src/request";
import { Alert, Button, TextField } from "@mui/material";
import { DatePicker } from "@mui/x-date-pickers/DatePicker";
import { Dayjs } from "dayjs";
import { FormikProps, useFormik } from "formik";
import { useId } from "react";
import { ObjectSchema } from "yup";
import { AppDialog } from "./ui/AppDialog";

export type FieldOptions<T extends object> = {
  key: keyof T;
  label: string;
  required: boolean;
} & (
  | {
      type: "text";
      multiline?: boolean;
    }
  | {
      type: "date";
      minDate?: Dayjs;
      maxDate?: Dayjs;
      beforeOther?: keyof T;
      afterOther?: keyof T;
      defaultMonthDate?: Dayjs;
    }
);
export type SectionOptions<T extends object> = {
  /** Heading; not needed if the dialog has only one section. */
  label?: string;
  subtitle?: string;
  fields: FieldOptions<T>[];
};

/** Dialog with a small form. Enter saves; faults show up after a first try. */
export function DialogBase<T extends { [k in string]: any }>({
  title,
  open,
  error,
  inProgress = false,
  sections,
  initialValues,
  validationSchema,
  onSubmit = () => {},
  onClose = () => {},
  onDelete,
  clearError = () => {},
}: {
  title: string;
  open: boolean;
  error?: any;
  inProgress?: boolean;
  sections: SectionOptions<T>[];
  initialValues: T;
  validationSchema: ObjectSchema<T>;
  onSubmit?: (values: T) => void;
  onClose?: () => void;
  onDelete?: () => void;
  clearError?: () => void;
}) {
  const formId = useId();
  const formik = useFormik<T>({
    initialValues,
    validationSchema,
    enableReinitialize: true,
    onSubmit,
  });

  return (
    <AppDialog
      open={open}
      title={title}
      onClose={onClose}
      actions={
        <>
          {onDelete && (
            <>
              <Button color="error" disabled={inProgress} onClick={onDelete}>
                Delete
              </Button>
              <div className="grow"></div>
            </>
          )}
          <Button disabled={inProgress} onClick={onClose}>
            Cancel
          </Button>
          <Button
            type="submit"
            form={formId}
            variant="contained"
            loading={inProgress}
          >
            Save
          </Button>
        </>
      }
    >
      <form
        id={formId}
        noValidate
        className="flex flex-col gap-6 pt-1.5"
        onSubmit={(event) => {
          // React would pass it on to a form around the dialog.
          event.stopPropagation();
          if (inProgress) event.preventDefault();
          else formik.handleSubmit(event);
        }}
      >
        {error && (
          <Alert severity="error" onClose={clearError}>
            {errorText(error)}
          </Alert>
        )}
        {sections.map((section, index) => (
          <fieldset
            key={index}
            className="grid min-w-0 gap-x-3 gap-y-4 sm:grid-cols-2"
          >
            {section.label && (
              <legend className="mb-3">
                <span className="block font-medium">{section.label}</span>
                {section.subtitle && (
                  <span className="block text-sm/5 text-fg-muted">
                    {section.subtitle}
                  </span>
                )}
              </legend>
            )}
            {section.fields.map((field, i) => (
              <div
                key={field.key as string}
                className={field.type === "text" ? "sm:col-span-2" : ""}
              >
                <Field
                  formik={formik}
                  field={field}
                  autoFocus={index === 0 && i === 0}
                />
              </div>
            ))}
          </fieldset>
        ))}
      </form>
    </AppDialog>
  );
}

function Field<T extends object>({
  formik,
  field,
  autoFocus,
}: {
  formik: FormikProps<T>;
  field: FieldOptions<T>;
  autoFocus: boolean;
}) {
  const isChanged =
    formik.values[field.key] !== formik.initialValues[field.key];
  const hasError = formik.touched[field.key] && !!formik.errors[field.key];
  const message =
    formik.touched[field.key] && (formik.errors[field.key] as string);

  switch (field.type) {
    case "text":
      return (
        <TextField
          id={field.key as string}
          label={field.label}
          value={formik.values[field.key]}
          onChange={formik.handleChange}
          // An empty field is no fault before the first try to save.
          onBlur={() =>
            isChanged && formik.setFieldTouched(field.key as string)
          }
          error={hasError}
          helperText={message}
          required={field.required}
          autoFocus={autoFocus}
          multiline={field.multiline}
          fullWidth
        />
      );
    case "date":
      return (
        <DatePicker
          label={field.label}
          value={(formik.values[field.key] as Dayjs | null) ?? null}
          minDate={
            ((field.afterOther
              ? (formik.values[field.afterOther] as Dayjs | null)
              : null) ?? field.minDate) as Dayjs | undefined
          }
          maxDate={
            ((field.beforeOther
              ? (formik.values[field.beforeOther] as Dayjs | null)
              : null) ?? field.maxDate) as Dayjs | undefined
          }
          referenceDate={field.defaultMonthDate as Dayjs | undefined}
          onChange={(val) => {
            // Formik expects the raw value here
            formik.setFieldValue(field.key as string, val);
          }}
          slotProps={{
            textField: {
              id: field.key as string,
              required: field.required,
              ...(hasError ? { error: true } : {}),
              helperText: message || undefined,
              onBlur: () =>
                isChanged && formik.setFieldTouched(field.key as string),
              fullWidth: true,
            },
          }}
        />
      );
  }
}
