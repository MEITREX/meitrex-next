import type { UserRoleInCourse } from "@/__generated__/MembersPageQuery.graphql";
import { PersonRemoveOutlined } from "@mui/icons-material";
import { IconButton, MenuItem, Select } from "@mui/material";
import { roleNames, roles } from "./roles";

export type Member = {
  /** Id in the Relay store, as memberships have none on the server. */
  recordId: string;
  userId: string;
  role: UserRoleInCourse;
  name: string;
  userName?: string;
  isSelf: boolean;
};

export function MemberRow({
  member: { name, userName, role, isSelf },
  canEdit,
  isOnlyAdministrator,
  isBusy,
  onRoleChange,
  onRemove,
}: {
  member: Member;
  canEdit: boolean;
  /** The server keeps at least one administrator in every course. */
  isOnlyAdministrator: boolean;
  isBusy: boolean;
  onRoleChange: (role: UserRoleInCourse) => void;
  onRemove: () => void;
}) {
  return (
    <li
      data-focus-item
      className="flex flex-wrap items-center gap-x-3 gap-y-2 px-3 py-2.5 sm:px-5"
    >
      <div className="min-w-0 grow basis-48">
        <p className="font-medium wrap-anywhere">
          {name}
          {isSelf && <span className="font-normal text-fg-muted"> (you)</span>}
        </p>
        {userName && userName !== name && (
          <p className="text-sm/5 text-fg-muted wrap-anywhere">{userName}</p>
        )}
        {canEdit && isOnlyAdministrator && (
          <p className="text-[13px]/[18px] text-fg-muted">
            The only administrator. Give someone else this role first to change
            it.
          </p>
        )}
      </div>
      {canEdit ? (
        <div className="flex max-sm:grow items-center gap-1">
          <Select
            size="small"
            value={role}
            disabled={isBusy || isOnlyAdministrator}
            onChange={(event) => onRoleChange(event.target.value)}
            inputProps={{ "aria-label": `Role of ${name}` }}
            className="max-sm:grow sm:w-44"
          >
            {roles.map((value) => (
              <MenuItem key={value} value={value}>
                {roleNames[value]}
              </MenuItem>
            ))}
          </Select>
          <IconButton
            aria-label={`Remove ${name}`}
            disabled={isBusy || isOnlyAdministrator}
            onClick={onRemove}
          >
            <PersonRemoveOutlined />
          </IconButton>
        </div>
      ) : (
        <span className="text-fg-muted">{roleNames[role]}</span>
      )}
    </li>
  );
}
