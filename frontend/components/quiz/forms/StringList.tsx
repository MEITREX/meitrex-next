import { Autocomplete, Chip, TextField } from "@mui/material";
import { useState } from "react";

/** Several short texts as chips. */
export function StringList({
  label,
  values,
  onChange,
  required,
}: {
  label: string;
  values: string[];
  onChange: (values: string[]) => void;
  required?: boolean;
}) {
  const [text, setText] = useState("");

  // Text that was typed but not confirmed must not get lost.
  function addTyped() {
    const added = text.trim();
    if (added && !values.includes(added)) onChange([...values, added]);
    setText("");
  }

  return (
    <Autocomplete
      multiple
      freeSolo
      options={[]}
      value={values}
      inputValue={text}
      onInputChange={(_, next) => setText(next)}
      onChange={(_, next: string[]) =>
        onChange(
          [...new Set(next.map((value) => value.trim()))].filter(Boolean),
        )
      }
      onBlur={addTyped}
      sx={{ width: { xs: "100%", sm: 560 }, maxWidth: "100%" }}
      renderValue={(list: readonly string[], getItemProps) =>
        list.map((value, index) => {
          const { key, ...props } = getItemProps({ index });
          return <Chip key={key} variant="outlined" label={value} {...props} />;
        })
      }
      renderInput={(params) => (
        <TextField
          {...params}
          label={label}
          required={required}
          helperText="Press Enter after each one"
        />
      )}
    />
  );
}
