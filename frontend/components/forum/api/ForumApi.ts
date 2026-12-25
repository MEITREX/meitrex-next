import type { ForumApiThreadDetailQuery$data } from "@/__generated__/ForumApiThreadDetailQuery.graphql";
import type { ForumApiThreadsQuery$data } from "@/__generated__/ForumApiThreadsQuery.graphql";
import { graphql } from "react-relay";

/** A thread as in lists: without the answers. */
export type ThreadSummary = NonNullable<
  ForumApiThreadsQuery$data["threadsByContentId"]
>[number];
export type ThreadWithPosts = NonNullable<
  ForumApiThreadDetailQuery$data["thread"]
>;
export type Post = ThreadWithPosts["posts"][number];

export const forumApiPostFragment = graphql`
  fragment ForumApiPostFragment on Post {
    id
    content
    creationTime
    authorId
    anonymous
    edited
    upvotedByUsers
    downvotedByUsers
  }
`;

export const forumApiThreadFragment = graphql`
  fragment ForumApiThreadFragment on Thread {
    __typename
    id
    title
    creationTime
    creatorId
    anonymous
    numberOfPosts
    threadContentReference {
      contentId
    }
    ... on InfoThread {
      info {
        ...ForumApiPostFragment @relay(mask: false)
      }
    }
    ... on QuestionThread {
      question {
        ...ForumApiPostFragment @relay(mask: false)
      }
      selectedAnswer {
        id
      }
    }
  }
`;

export const forumApiThreadsQuery = graphql`
  query ForumApiThreadsQuery(
    $courseId: UUID!
    $contentId: UUID!
    $hasContentId: Boolean!
  ) {
    threadsByContentId(id: $contentId) @include(if: $hasContentId) {
      ...ForumApiThreadFragment @relay(mask: false)
    }
    forumByCourseId(id: $courseId) @skip(if: $hasContentId) {
      id
      threads {
        ...ForumApiThreadFragment @relay(mask: false)
      }
    }
  }
`;

export const forumApiOpenQuestionQuery = graphql`
  query ForumApiOpenQuestionQuery($id: UUID!) {
    openQuestionByCourseId(id: $id) {
      ...ForumApiThreadFragment @relay(mask: false)
    }
  }
`;

export const forumApiThreadDetailQuery = graphql`
  query ForumApiThreadDetailQuery($id: UUID!) {
    thread(id: $id) {
      ...ForumApiThreadFragment @relay(mask: false)
      posts {
        ...ForumApiPostFragment @relay(mask: false)
        reference {
          id
          content
          authorId
          anonymous
        }
      }
    }
  }
`;

export const forumApiForumMembersQuery = graphql`
  query ForumApiForumMembersQuery($id: UUID!) {
    forumByCourseId(id: $id) {
      id
      userIds
      staff {
        userId
        role
      }
    }
  }
`;

/** The nickname "Prof. Meier" makes nobody a lecturer, so staff are marked. */
export const forumApiStaffQuery = graphql`
  query ForumApiStaffQuery($courseId: UUID!) {
    forumByCourseId(id: $courseId) {
      id
      staff {
        userId
        role
      }
    }
  }
`;

export const forumApiNamesQuery = graphql`
  query ForumApiNamesQuery($ids: [UUID!]!) {
    findPublicUserInfos(ids: $ids) {
      id
      userName
      nickname
    }
  }
`;

export const forumApiCurrentUserQuery = graphql`
  query ForumApiCurrentUserQuery {
    currentUserInfo {
      id
      realmRoles
      courseMemberships {
        courseId
        role
        course {
          id
        }
      }
    }
  }
`;

export const forumApiContentNameQuery = graphql`
  query ForumApiContentNameQuery($id: UUID!) {
    findContentsByIds(ids: [$id]) {
      id
      metadata {
        name
      }
    }
  }
`;

export const forumApiCourseNameQuery = graphql`
  query ForumApiCourseNameQuery($id: UUID!) {
    coursesByIds(ids: [$id]) {
      id
      title
    }
  }
`;

export const forumApiCreateQuestionThreadMutation = graphql`
  mutation ForumApiCreateQuestionThreadMutation($thread: InputQuestionThread!) {
    createQuestionThread(thread: $thread) {
      id
    }
  }
`;

export const forumApiCreateInfoThreadMutation = graphql`
  mutation ForumApiCreateInfoThreadMutation($thread: InputInfoThread!) {
    createInfoThread(thread: $thread) {
      id
    }
  }
`;

export const forumApiDeleteThreadMutation = graphql`
  mutation ForumApiDeleteThreadMutation($threadId: UUID!) {
    deleteThread(threadId: $threadId) {
      id
    }
  }
`;

export const forumApiAddPostMutation = graphql`
  mutation ForumApiAddPostMutation($post: InputPost!) {
    addPost(post: $post) {
      ...ForumApiPostFragment @relay(mask: false)
      reference {
        id
        content
        authorId
        anonymous
      }
    }
  }
`;

export const forumApiUpdatePostMutation = graphql`
  mutation ForumApiUpdatePostMutation($post: InputPost!) {
    updatePost(post: $post) {
      ...ForumApiPostFragment @relay(mask: false)
    }
  }
`;

export const forumApiDeletePostMutation = graphql`
  mutation ForumApiDeletePostMutation($postId: UUID!) {
    deletePost(postId: $postId) {
      id
    }
  }
`;

export const forumApiUpvotePostMutation = graphql`
  mutation ForumApiUpvotePostMutation($postId: UUID!) {
    upvotePost(postId: $postId) {
      id
      upvotedByUsers
      downvotedByUsers
    }
  }
`;

export const forumApiDownvotePostMutation = graphql`
  mutation ForumApiDownvotePostMutation($postId: UUID!) {
    downvotePost(postId: $postId) {
      id
      upvotedByUsers
      downvotedByUsers
    }
  }
`;

export const forumApiSelectAnswerMutation = graphql`
  mutation ForumApiSelectAnswerMutation($postId: UUID!) {
    selectAnswer(postId: $postId) {
      id
      selectedAnswer {
        id
      }
    }
  }
`;

export const forumApiForumActivityQuery = graphql`
  query ForumApiForumActivityQuery($id: UUID!) {
    forumActivity(id: $id) {
      courseId
      creationTime
      thread {
        id
        creatorId
        anonymous
        title
      }
      post {
        id
        content
        authorId
        anonymous
      }
    }
  }
`;

export const forumApiOtherUserForumActivityQuery = graphql`
  query ForumApiOtherUserForumActivityQuery($id: UUID!) {
    otherUserForumActivityByUserId(otherUserId: $id) {
      courseId
      creationTime
      thread {
        id
        creatorId
        anonymous
        title
      }
      post {
        id
        content
        authorId
        anonymous
      }
    }
  }
`;

export const forumApiForumActivityUserQuery = graphql`
  query ForumApiForumActivityUserQuery {
    forumActivityByUserId {
      courseId
      creationTime
      thread {
        id
        creatorId
        anonymous
        title
      }
      post {
        id
        content
        authorId
        anonymous
      }
    }
  }
`;
