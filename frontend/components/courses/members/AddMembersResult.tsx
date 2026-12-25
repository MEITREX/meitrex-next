import { Alert } from "@mui/material";
import type { AddedMembers } from "./AddMembersDialog";
import { publicName } from "@/src/publicName";
import { roleNames } from "./roles";
import { type MemberNames, useMemberNames } from "./useMemberNames";

type Membership = AddedMembers["added"][number];

const attributes = {
  USER_NAME: "user name",
  EMAIL_ADDRESS: "e-mail address",
  ID: "id",
};

/** Who was added, and how each person was found, so that a mix-up is noticed. */
export function AddMembersResult({
  result: { added, alreadyMembers, matches, notFound, notFoundHint },
}: {
  result: AddedMembers;
}) {
  const names = useMemberNames(
    [...added, ...alreadyMembers].map(({ userId }) => userId),
  );
  const describe = ({ userId, user }: Membership) => {
    const name =
      names.get(userId)?.name ?? (user ? publicName(user) : "Unknown user");
    const found = matches
      .filter((match) => match.userId === userId)
      .map(({ entry, foundBy }) => {
        const attribute = attributes[foundBy as keyof typeof attributes];
        return entry === name ? attribute : `${attribute} ${entry}`;
      });
    return `${name}, found by ${found.join(" and ")}`;
  };

  return (
    <>
      {added.length > 0 && (
        <Alert severity="success">
          <p className="font-medium">
            {added.length === 1
              ? "1 person added. Is it the right one?"
              : `${added.length} people added. Are they the right ones?`}
          </p>
          <People
            entries={added.map((x) => ({ id: x.userId, text: describe(x) }))}
          />
          {added.some(({ userId }) => isNameless(names.get(userId))) && (
            <p className="mt-1">
              You see the real name of a person once they have opened the
              course.
            </p>
          )}
        </Alert>
      )}
      {alreadyMembers.length > 0 && (
        <Alert severity="info">
          <p className="font-medium">
            {alreadyMembers.length === 1
              ? "Already a member, the role stays the same"
              : `${alreadyMembers.length} were members already, their roles stay the same`}
          </p>
          <People
            entries={alreadyMembers.map((x) => ({
              id: x.userId,
              text: `${describe(x)}, ${roleNames[x.role].toLowerCase()}`,
            }))}
          />
        </Alert>
      )}
      {notFound.length > 0 && (
        <Alert severity="warning">
          <p className="font-medium">
            {notFound.length === 1
              ? "1 entry not found"
              : `${notFound.length} entries not found`}
          </p>
          <p>
            {notFoundHint} You can correct{" "}
            {notFound.length === 1 ? "it" : "them"} below.
          </p>
        </Alert>
      )}
    </>
  );
}

const isNameless = (names: MemberNames | undefined) =>
  names !== undefined && names.name === names.userName;

function People({ entries }: { entries: { id: string; text: string }[] }) {
  return (
    <ul className="mt-1 max-h-48 overflow-y-auto">
      {entries.map(({ id, text }) => (
        <li key={id} className="wrap-anywhere">
          {text}
        </li>
      ))}
    </ul>
  );
}
