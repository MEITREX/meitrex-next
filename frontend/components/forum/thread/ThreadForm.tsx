import type { ForumApiContentNameQuery } from "@/__generated__/ForumApiContentNameQuery.graphql";
import type { ForumApiCreateInfoThreadMutation } from "@/__generated__/ForumApiCreateInfoThreadMutation.graphql";
import type { ForumApiCreateQuestionThreadMutation } from "@/__generated__/ForumApiCreateQuestionThreadMutation.graphql";
import type { ForumApiForumMembersQuery } from "@/__generated__/ForumApiForumMembersQuery.graphql";
import { RequestError, toRequestError, useRequest } from "@/src/request";
import { ChevronLeft } from "@mui/icons-material";
import {
  Alert,
  Button,
  TextField,
  ToggleButton,
  ToggleButtonGroup,
} from "@mui/material";
import { Link, useRouter } from "@/src/navigation";
import { type FormEvent, Suspense, useState } from "react";
import { useLazyLoadQuery } from "react-relay";
import {
  forumApiContentNameQuery,
  forumApiCreateInfoThreadMutation,
  forumApiCreateQuestionThreadMutation,
  forumApiForumMembersQuery,
} from "../api/ForumApi";
import { isBlank } from "../richTextEditor/html";
import TextEditor from "../richTextEditor/TextEditor";
import { AnonymousChoice } from "../shared/AnonymousChoice";
import { useForumPlace } from "../useForum";

const MAX_TITLE_LENGTH = 255;

export default function ThreadForm() {
  const { courseId, contentId, href } = useForumPlace();
  const router = useRouter();
  const { forumByCourseId: forum } =
    useLazyLoadQuery<ForumApiForumMembersQuery>(forumApiForumMembersQuery, {
      id: courseId,
    });

  const [isQuestion, setQuestion] = useState(true);
  const [title, setTitle] = useState("");
  const [content, setContent] = useState("");
  const [isAnonymous, setAnonymous] = useState(false);
  const [error, setError] = useState<string | null>(null);

  const [createQuestion, isCreatingQuestion] =
    useRequest<ForumApiCreateQuestionThreadMutation>(
      forumApiCreateQuestionThreadMutation,
    );
  const [createInfo, isCreatingInfo] =
    useRequest<ForumApiCreateInfoThreadMutation>(
      forumApiCreateInfoThreadMutation,
    );
  const isSending = isCreatingQuestion || isCreatingInfo;

  async function handleSubmit(event: FormEvent) {
    event.preventDefault();
    if (isSending) return;
    if (!title.trim()) return setError("Please enter a title.");
    if (isBlank(content)) return setError("Please write a text.");
    setError(null);
    try {
      if (!forum) throw new RequestError("This course has no forum yet.");
      const common = {
        forumId: forum.id,
        title: title.trim(),
        threadContentReference: contentId ? { contentId } : undefined,
      };
      const post = { content, anonymous: isAnonymous };
      const id = isQuestion
        ? (await createQuestion({ thread: { ...common, question: post } }))
            .createQuestionThread?.id
        : (await createInfo({ thread: { ...common, info: post } }))
            .createInfoThread?.id;
      // "Back" should lead to the list and not to the form again.
      router.replace(id ? `${href}/${id}` : href);
    } catch (caught) {
      setError(toRequestError(caught).message);
    }
  }

  return (
    <div className="flex max-w-3xl flex-col gap-4">
      <Button
        component={Link}
        href={href}
        startIcon={<ChevronLeft />}
        sx={{ alignSelf: "start", ml: -1 }}
      >
        All threads
      </Button>
      <div>
        <h2 className="text-[22px]/7 font-medium">New thread</h2>
        {contentId && (
          <Suspense fallback={null}>
            <About contentId={contentId} />
          </Suspense>
        )}
      </div>
      <form onSubmit={handleSubmit} className="flex flex-col gap-4">
        <ToggleButtonGroup
          exclusive
          size="small"
          aria-label="Kind of thread"
          value={isQuestion}
          onChange={(_, next: boolean | null) =>
            next !== null && setQuestion(next)
          }
        >
          <ToggleButton value sx={{ textTransform: "none", px: 2 }}>
            Question
          </ToggleButton>
          <ToggleButton value={false} sx={{ textTransform: "none", px: 2 }}>
            Information
          </ToggleButton>
        </ToggleButtonGroup>
        <TextField
          label="Title"
          required
          fullWidth
          value={title}
          onChange={(event) => setTitle(event.target.value)}
          slotProps={{ htmlInput: { maxLength: MAX_TITLE_LENGTH } }}
        />
        <TextEditor label="Text" onContentChange={setContent} />
        <AnonymousChoice checked={isAnonymous} onChange={setAnonymous} />
        {error && <Alert severity="error">{error}</Alert>}
        <Button
          type="submit"
          variant="contained"
          disabled={isSending}
          sx={{ alignSelf: "start" }}
        >
          Post
        </Button>
      </form>
    </div>
  );
}

function About({ contentId }: { contentId: string }) {
  const { findContentsByIds } = useLazyLoadQuery<ForumApiContentNameQuery>(
    forumApiContentNameQuery,
    { id: contentId },
  );
  const name = findContentsByIds.at(0)?.metadata.name;
  return name ? (
    <p className="wrap-anywhere text-fg-muted">About “{name}”</p>
  ) : null;
}
