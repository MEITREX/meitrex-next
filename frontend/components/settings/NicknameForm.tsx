import { errorText } from "@/src/request";
import { Button } from "@mui/material";
import { useState } from "react";
import toast from "react-hot-toast";
import { NicknameField } from "./NicknameField";
import { useSetNickname } from "./useSetNickname";

export function NicknameForm({ nickname }: { nickname: string }) {
  const [value, setValue] = useState(nickname);
  const [setNickname, isSaving] = useSetNickname();
  const [error, setError] = useState<string>();
  const trimmed = value.trim();

  return (
    <form
      className="max-w-md"
      onSubmit={(event) => {
        event.preventDefault();
        setNickname({
          variables: { nickname: trimmed },
          onError: (error) => setError(errorText(error)),
          onCompleted({ setNickname: { nickname } }) {
            // The server may have tidied it up.
            setValue(nickname);
            toast.success(nickname ? "Nickname saved" : "Nickname removed");
          },
        });
      }}
    >
      <p className="mb-3 text-fg-muted">
        Other people see this name in the forum and on leaderboards, instead of
        your user name. Nobody else can have the same one.
      </p>
      <NicknameField
        value={value}
        onChange={(newValue) => {
          setValue(newValue);
          setError(undefined);
        }}
        error={error}
      />
      <Button
        type="submit"
        variant="contained"
        loading={isSaving}
        disabled={trimmed === nickname}
        sx={{ mt: 2 }}
      >
        Save nickname
      </Button>
    </form>
  );
}
