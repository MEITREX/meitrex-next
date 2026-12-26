# media

Three areas with files in common: **media records** (material), **submissions** (files that students hand in) and the **forum**.

| | |
|---|---|
| API | [Media, submissions, forum](../../reference/graphql/media.md) |
| Settings | [Allowed files and sizes](../../reference/settings.md#files-forum-and-submissions) |
| Called by others through | `MediaApi` |
| Publishes | New files, links between contents and files, work on material, activity in the forum |

## Where things are

| Package | Content |
|---|---|
| `upload` | Everything about files in the object storage. Records and submissions both use it |
| `record` | Media records, who may see and change them, progress on them |
| `submission` | Exercises with a deadline, solutions, results |
| `forum` | Threads, answers, votes, cleaning of texts |

## An upload

The browser first says how large the file is. `UploadPolicy` checks this, and the address then takes only a file of exactly that size.
`Uploads` remembers each address that was handed out. When a file has arrived, the policy checks size and type again. If only some
types are allowed, it also compares the first bytes for the types in `FileSignature`; this finds mistakes and simple tricks, not
malware. Then the object is copied to a key of its own, but only if it is still the version that was checked. Only
now it counts, and the previous version is deleted.

To take in files of a new kind, implement `UploadReceiver`. You then get the checks and the cleaning up without further work.
The way of a file through the platform is in [How things travel](../flows.md#a-file).

The PDF that docproc makes from an Office file goes the same way: it is stored under `….unchecked.pdf`, checked, and copied.

Students have limits for each exercise, so that nobody can fill the store: number of hand-ins and files, bytes, and addresses in a
quarter of an hour. All of them are in `MediaSettings`.

## Who gets a file

`MediaRecordService.openable` decides, for downloads as well as for search and tutor. Staff of a course get all its files.
Students get a file only if a content that is open to them shows it, in a course of the record. "Shows" means:

- the record is linked to the content, or
- a text of the assessment embeds it, such as a picture in a question. The assessment modules name these in
  `AssessmentContentMutatedEvent.embeddedMediaRecordIds`. **A module whose texts get embedded files must fill this in**,
  otherwise students don't see them.

A record that is only in the list of the course is closed to students. "New material" is told by `MaterialNotices`: once for
each file and course, when a content with it is open.

## Good to know

- **A media record belongs to the person who uploaded it**, not to a course. It outlives contents and courses and can be used in several.
  Administrators of any of these courses may use it in further places. To rename, replace or delete it, one must be
  administrator of **all** of them, or its creator while no course uses it. Others get the code `USED_IN_OTHER_COURSE` and
  can take it out of their course with `removeMediaRecordsFromCourse`.
- The files of a solution with a published result can't be changed. After **Take back** they can. A file that is still on
  its way when the result is published is refused: `Uploads` checks again when it takes a file over. Whoever changes a
  hand-in locks the exercise, then the solution, then its files, in this order.
- A tutor grades the files they have seen. The browser names them in `InputResult.fileIds`; if the student has exchanged
  one since, the first result is not published and the code is `FILES_CHANGED`.
- Working on a file brings points only through a media content. A picture in a question can be opened, but not worked on.
- Names say nothing about who teaches. The forum gets the roles from the membership (`Forum.staff`).
- Objects are deleted through `Disposal`, never inside a transaction. See [Deletion](../deletion.md#files).
- If the original is an Office file, a PDF made by docproc lies next to it.
- Submissions are checked against the course the exercise really belongs to, whatever course the request names.
- Forum posts are cleaned before they are stored: only markup of our own editor stays, and swear words are
  replaced if the course wants it.
- Notifications about posts never name the author, see [notification](notification.md).
- Anonymous posts bring [no points](../../decisions/0025-anonymous-posts.md), otherwise the points would give the author away.
