import { Casino } from "@mui/icons-material";
import { IconButton, InputAdornment, TextField } from "@mui/material";
import { randomNickname } from "./randomNickname";
import { MAX_NICKNAME_LENGTH } from "./useSetNickname";

export function NicknameField({
  value,
  onChange,
  error,
}: {
  value: string;
  /** Why the name could not be saved. */
  error?: string;
  onChange: (nickname: string) => void;
}) {
  return (
    <TextField
      fullWidth
      label="Nickname"
      value={value}
      onChange={(event) => onChange(event.target.value)}
      autoComplete="off"
      error={!!error}
      helperText={error}
      slotProps={{
        htmlInput: { maxLength: MAX_NICKNAME_LENGTH },
        input: {
          endAdornment: (
            <InputAdornment position="end">
              <IconButton
                edge="end"
                aria-label="Suggest another nickname"
                onClick={() => onChange(randomNickname())}
              >
                <Casino />
              </IconButton>
            </InputAdornment>
          ),
        },
      }}
    />
  );
}
