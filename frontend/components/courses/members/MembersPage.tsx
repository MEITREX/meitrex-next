import type {
  MembersPageQuery,
  UserRoleInCourse,
} from "@/__generated__/MembersPageQuery.graphql";
import type { MembersPageRemoveMutation } from "@/__generated__/MembersPageRemoveMutation.graphql";
import type { MembersPageUpdateMutation } from "@/__generated__/MembersPageUpdateMutation.graphql";
import { dataAfterLeaving } from "@/components/courses/shared/dataAfterLeaving";
import { DELETED_USER_NAME } from "@/src/deletedUser";
import { publicName } from "@/src/publicName";
import { type PublicSettings, usePublicSettings } from "@/src/publicSettings";
import { useRequest } from "@/src/request";
import { toastError } from "@/components/courses/lecturer/toastError";
import { ConfirmationDialog } from "@/components/dialogs/ConfirmationDialog";
import { useKeepFocus } from "@/components/courses/shared/useKeepFocus";
import { EmptyState } from "@/components/ui/EmptyState";
import { PersonAddOutlined, Search } from "@mui/icons-material";
import { Button, InputAdornment, MenuItem, TextField } from "@mui/material";
import { orderBy } from "lodash-es";
import { useRouter } from "@/src/navigation";
import { useDeferredValue, useRef, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";
import type { RecordSourceSelectorProxy } from "relay-runtime";
import { AddMembersDialog } from "./AddMembersDialog";
import { type Member, MemberRow } from "./MemberRow";
import { roles, roleNames } from "./roles";
import { useMemberNames } from "./useMemberNames";

const PAGE_SIZE = 50;

/** A change that needs a second thought; no role means removal. */
type Change = { member: Member; role?: UserRoleInCourse };

export function MembersPage({
  courseId,
  canEdit,
}: {
  courseId: string;
  /** Tutors may only read the list. */
  canEdit: boolean;
}) {
  const router = useRouter();
  const settings = usePublicSettings(courseId);
  const [fetchKey, setFetchKey] = useState(0);
  const { coursesByIds, currentUserInfo } = useLazyLoadQuery<MembersPageQuery>(
    graphql`
      query MembersPageQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          memberships {
            __id
            role
            userId
            user {
              id
              userName
              nickname
            }
          }
        }
        currentUserInfo {
          id
        }
      }
    `,
    { courseId },
    { fetchKey, fetchPolicy: "store-and-network" },
  );
  const [updateMembership, isUpdating] = useRequest<MembersPageUpdateMutation>(
    graphql`
      mutation MembersPageUpdateMutation($input: CourseMembershipInput!) {
        updateMembership(input: $input) {
          role
          userId
        }
      }
    `,
  );
  const [removeMembership, isRemoving] = useRequest<MembersPageRemoveMutation>(
    graphql`
      mutation MembersPageRemoveMutation($input: CourseMembershipInput!) {
        deleteMembership(input: $input) {
          userId
        }
      }
    `,
  );

  const { memberships } = coursesByIds[0];
  const names = useMemberNames(memberships.map(({ userId }) => userId));
  const members = orderBy(
    memberships.map(({ __id, role, userId, user }): Member => ({
      recordId: __id,
      userId,
      role,
      name:
        names.get(userId)?.name ??
        (user ? publicName(user) : DELETED_USER_NAME),
      userName: names.get(userId)?.userName,
      isSelf: userId === currentUserInfo.id,
    })),
    [({ role }) => roles.indexOf(role), ({ name }) => name.toLowerCase()],
    ["desc", "asc"],
  );
  const administrators = members.filter(
    ({ role }) => role === "ADMINISTRATOR",
  ).length;

  const [search, setSearch] = useState("");
  const [roleFilter, setRoleFilter] = useState<UserRoleInCourse | "ALL">("ALL");
  const [limit, setLimit] = useState(PAGE_SIZE);
  const [isAdding, setIsAdding] = useState(false);
  const [change, setChange] = useState<Change | null>(null);
  const words = useDeferredValue(search)
    .toLowerCase()
    .split(/\s+/)
    .filter(Boolean);
  const found = members.filter(({ name, userName, role }) => {
    const text = `${name} ${userName ?? ""}`.toLowerCase();
    return (
      (roleFilter === "ALL" || role === roleFilter) &&
      words.every((word) => text.includes(word))
    );
  });

  function setOwnRole(
    store: RecordSourceSelectorProxy,
    role: UserRoleInCourse | null,
  ) {
    const user = store.get(currentUserInfo.id);
    const own = user?.getLinkedRecords("courseMemberships");
    if (!user || !own) return;
    const isThisCourse = (x: (typeof own)[number]) =>
      (x.getValue("courseId") ?? x.getLinkedRecord("course")?.getDataID()) ===
      courseId;
    if (role) own.find(isThisCourse)?.setValue(role, "role");
    else {
      user.setLinkedRecords(
        own.filter((x) => !isThisCourse(x)),
        "courseMemberships",
      );
    }
  }

  async function apply({ member, role }: Change) {
    setChange(null);
    const { recordId, userId, isSelf } = member;
    try {
      if (role) {
        await updateMembership(
          { input: { courseId, userId, role } },
          (store) => {
            store.get(recordId)?.setValue(role, "role");
            if (isSelf) setOwnRole(store, role);
          },
        );
        if (isSelf) router.push(`/courses/${courseId}`);
      } else {
        await removeMembership(
          { input: { courseId, userId, role: member.role } },
          (store) => {
            const course = store.get(courseId);
            const all = course?.getLinkedRecords("memberships");
            course?.setLinkedRecords(
              all?.filter((x) => x.getDataID() !== recordId) ?? [],
              "memberships",
            );
            if (isSelf) setOwnRole(store, null);
          },
        );
        if (isSelf) router.push("/courses");
      }
    } catch (error) {
      toastError(error);
    }
  }

  function handleRoleChange(member: Member, role: UserRoleInCourse) {
    if (member.isSelf || role === "ADMINISTRATOR") setChange({ member, role });
    else void apply({ member, role });
  }

  const rootRef = useRef<HTMLDivElement>(null);
  useKeepFocus(rootRef);

  return (
    <div ref={rootRef} className="flex flex-col gap-4">
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 className="text-[19px]/6 font-medium">
          {members.length === 1 ? "1 member" : `${members.length} members`}
        </h2>
        {canEdit && (
          <Button
            variant="contained"
            startIcon={<PersonAddOutlined />}
            onClick={() => setIsAdding(true)}
          >
            Add members
          </Button>
        )}
      </div>
      <div className="flex flex-wrap gap-3">
        <TextField
          type="search"
          label="Search by name"
          value={search}
          onChange={(event) => {
            setSearch(event.target.value);
            setLimit(PAGE_SIZE);
          }}
          slotProps={{
            input: {
              startAdornment: (
                <InputAdornment position="start">
                  <Search />
                </InputAdornment>
              ),
            },
          }}
          className="min-w-0 grow basis-60"
        />
        <TextField
          select
          label="Role"
          value={roleFilter}
          onChange={(event) => {
            setRoleFilter(event.target.value as UserRoleInCourse | "ALL");
            setLimit(PAGE_SIZE);
          }}
          className="grow basis-40 sm:max-w-56"
        >
          <MenuItem value="ALL">All roles</MenuItem>
          {roles.map((role) => (
            <MenuItem key={role} value={role}>
              {roleNames[role]}
            </MenuItem>
          ))}
        </TextField>
      </div>

      {found.length === 0 ? (
        <EmptyState title="Nobody found" icon={<Search />}>
          No member matches your search.
        </EmptyState>
      ) : (
        <ul className="divide-y divide-line-strong rounded-card border border-line-strong">
          {found.slice(0, limit).map((member) => (
            <MemberRow
              key={member.userId}
              member={member}
              canEdit={canEdit}
              isOnlyAdministrator={
                administrators === 1 && member.role === "ADMINISTRATOR"
              }
              isBusy={isUpdating || isRemoving}
              onRoleChange={(role) => handleRoleChange(member, role)}
              onRemove={() => setChange({ member })}
            />
          ))}
        </ul>
      )}
      {found.length > limit && (
        <Button onClick={() => setLimit(limit + PAGE_SIZE)}>
          Show more ({found.length - limit} left)
        </Button>
      )}

      {isAdding && (
        <AddMembersDialog
          courseId={courseId}
          onAdded={() => setFetchKey((key) => key + 1)}
          onClose={() => setIsAdding(false)}
        />
      )}
      <ConfirmationDialog
        open={change !== null}
        {...(change ? question(change, settings) : { title: "", message: "" })}
        onConfirm={() => change && void apply(change)}
        onCancel={() => setChange(null)}
      />
    </div>
  );
}

function question(
  { member: { name, isSelf }, role }: Change,
  settings: PublicSettings,
) {
  if (!role) {
    return {
      title: isSelf ? "Leave course" : "Remove member",
      message: `${
        isSelf
          ? "Do you really want to remove yourself from this course? You will no longer be able to open it."
          : `Do you really want to remove ${name} from this course?`
      } ${dataAfterLeaving(settings, isSelf)}`,
      confirmText: "Remove",
      severity: "error" as const,
    };
  }
  return {
    title: "Change role",
    message: isSelf
      ? `Do you really want to change your own role to ${roleNames[role].toLowerCase()}? You will no longer be able to manage this course, and only another administrator can undo this.`
      : `Administrators can change everything in the course, including its members. Make ${name} an administrator?`,
    confirmText: "Change role",
    severity: isSelf ? ("error" as const) : ("info" as const),
  };
}
