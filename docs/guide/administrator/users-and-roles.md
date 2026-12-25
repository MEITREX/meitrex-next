# Users and roles

MEITREX has two kinds of roles:

- **Roles for the platform** are given in Keycloak, the service that people sign in with.
- **Roles in a course** (student, tutor, administrator) are given by the administrators of the course. See
  [Members and roles](../lecturer/members.md).

## Roles for the platform

| Role in Keycloak | Allows |
|---|---|
| none | joining courses |
| `course-creator` | creating courses |
| `super-user` | everything: all courses, and the page **Administration** |

Give `course-creator` to everyone who teaches. Give `super-user` to as few people as possible: they can open every course
and see all results.

## Give someone a role

1. Open the Keycloak console. [Users and sign-in](../../operations/kubernetes.md#users-and-sign-in) says how to reach it.
2. Choose the realm of MEITREX, then **Users**, and open the person.
3. Under **Role mapping**, assign the role.
4. Ask the person to sign out and in again.

Names, too, are kept in Keycloak. It can take ten minutes until MEITREX shows a change.

## Add and remove people

Accounts are created in Keycloak: by hand, by registration, or from the directory of your university. Which way fits is a
decision for the [installation](../../operations/kubernetes.md#users-and-sign-in).

A person appears in MEITREX after the first sign-in. If you block an account in Keycloak, the person can't sign in any more, but all
data stays.

## Delete a person

1. Open **Administration**, then **Users**.
2. Enter the complete user name, e-mail address or id. There is no list of all users.
3. Select **Delete user** and type the user name to confirm.

This can't be undone, and grades are deleted too. [Deleted data](../../concepts/deletion.md#a-user) lists what is deleted and what
stays. If your installation uses EduIDE, note the user name first: its operator needs it to delete workspaces.

The page warns you if a course loses its only administrator. If MEITREX may not delete the account itself, it tells you. Then
delete the account in your directory too, or the person can sign in again after about a day and starts from scratch.

A `super-user` can only be deleted by another one.

Two settings do this without you:

- **Users may delete their account** lets people do it themselves under **Settings**, **Your data**. It is off at first.
- **Delete data of missing accounts** deletes the data
  [30 days](../../reference/settings.md#user-missing-accounts-keep-days) after an account has disappeared from Keycloak.

## If a course has lost its administrator

A `super-user` can open any course. Open it under **Courses**, then **Members**, and give somebody the role
**Administrator**.

## Frequent questions

**A lecturer doesn't find "Add course".** The role `course-creator` is missing, or the person has not signed in again since,
or is in the student view.

**A lecturer can't add a student.** The student has no account yet and must sign in once. Or the lecturer entered an e-mail
address that is not marked as verified in Keycloak. The user name always works, unless it contains an `@`.

**Somebody has forgotten the password.** Reset it in Keycloak, or in the directory of your university.
