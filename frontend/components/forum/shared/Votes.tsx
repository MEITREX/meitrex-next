import type { ForumApiDownvotePostMutation } from "@/__generated__/ForumApiDownvotePostMutation.graphql";
import type { ForumApiUpvotePostMutation } from "@/__generated__/ForumApiUpvotePostMutation.graphql";
import { toRequestError, useRequest } from "@/src/request";
import { ArrowDownward, ArrowUpward } from "@mui/icons-material";
import { IconButton } from "@mui/material";
import toast from "react-hot-toast";
import {
  forumApiDownvotePostMutation,
  forumApiUpvotePostMutation,
  type Post,
} from "../api/ForumApi";
import { useForumUser } from "../useForum";

/** Voting the same way again takes the vote back. */
export function Votes({
  post: { id, upvotedByUsers, downvotedByUsers },
}: {
  post: Pick<Post, "id" | "upvotedByUsers" | "downvotedByUsers">;
}) {
  const user = useForumUser();
  const [voteUp, isVotingUp] = useRequest<ForumApiUpvotePostMutation>(
    forumApiUpvotePostMutation,
  );
  const [voteDown, isVotingDown] = useRequest<ForumApiDownvotePostMutation>(
    forumApiDownvotePostMutation,
  );
  const isBusy = isVotingUp || isVotingDown;
  const isUp = upvotedByUsers.includes(user.id);
  const isDown = downvotedByUsers.includes(user.id);
  const score = upvotedByUsers.length - downvotedByUsers.length;

  async function vote(send: typeof voteUp | typeof voteDown) {
    if (isBusy) return;
    try {
      await send({ postId: id });
    } catch (error) {
      toast.error(toRequestError(error).message);
    }
  }

  return (
    <div
      role="group"
      aria-label="Votes"
      className="flex flex-none flex-col items-center"
    >
      <IconButton
        aria-label="Vote up"
        aria-pressed={isUp}
        color={isUp ? "primary" : "default"}
        onClick={() => vote(voteUp)}
      >
        <ArrowUpward />
      </IconButton>
      <span aria-label={`${score} points`} className="font-medium tabular-nums">
        {score}
      </span>
      <IconButton
        aria-label="Vote down"
        aria-pressed={isDown}
        color={isDown ? "primary" : "default"}
        onClick={() => vote(voteDown)}
      >
        <ArrowDownward />
      </IconButton>
    </div>
  );
}
