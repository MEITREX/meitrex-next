import { useGradingTableSaveMutation } from "@/__generated__/useGradingTableSaveMutation.graphql";
import { useCallback, useEffect, useMemo, useState } from "react";
import { graphql } from "react-relay";
import toast from "react-hot-toast";
import { plural } from "../shared/format";
import { toRequestError, useRequest } from "@/src/request";
import {
  cellText,
  changesOf,
  type Column,
  columnGroups,
  type GradedAssignment,
  parseClipboard,
  parseCredits,
  pasteBlock,
  requiredCredits,
  setCell,
  storedCredits,
  type StoredGrading,
  summarize,
  type Table,
  toCalls,
  withoutSaved,
} from "./model";

/** The server takes at most this many students in one call. */
const STUDENTS_PER_CALL = 200;

/**
 * What tutors typed but did not save, by assignment. It outlives the page, so
 * that the "back" of the browser, which can't be stopped, loses nothing.
 */
const drafts = new Map<string, Table<string>>();

export type GradingTableState = ReturnType<typeof useGradingTable>;

/** Everything a tutor enters for one assignment, and saving it. */
export function useGradingTable(
  assessmentId: string,
  assignment: GradedAssignment,
  stored: readonly StoredGrading[],
) {
  const groups = useMemo(() => columnGroups(assignment), [assignment]);
  const columns = useMemo<Column[]>(
    () => groups.flatMap((group) => group.columns),
    [groups],
  );
  const required = requiredCredits(assignment);

  const [saved, setSaved] = useState(() => storedCredits(stored));
  const [edits, setEdits] = useState<Table<string>>(
    () => drafts.get(assessmentId) ?? {},
  );
  const [isSaving, setSaving] = useState(false);
  const [failure, setFailure] = useState<{
    message: string;
    savedStudents: number;
    allStudents: number;
  }>();
  const [pasted, setPasted] = useState<{
    message: string;
    before: Table<string>;
  }>();

  useEffect(() => {
    if (Object.keys(edits).length > 0) drafts.set(assessmentId, edits);
    else drafts.delete(assessmentId);
  }, [assessmentId, edits]);

  const [save] = useRequest<useGradingTableSaveMutation>(graphql`
    mutation useGradingTableSaveMutation(
      $assessmentId: UUID!
      $gradings: [GradingInput!]!
    ) {
      saveGradings(assessmentId: $assessmentId, gradings: $gradings) {
        studentId
        achievedCredits
        exerciseGradings {
          itemId
          achievedCredits
          subexerciseGradings {
            itemId
            achievedCredits
          }
        }
      }
    }
  `);

  const { changes, invalid } = useMemo(
    () => changesOf(columns, saved, edits),
    [columns, saved, edits],
  );

  const edit = useCallback(
    (studentId: string, columnId: string, text: string | undefined) => {
      setPasted(undefined);
      setEdits((old) => setCell(old, studentId, columnId, text));
    },
    [],
  );

  /** When leaving a cell: "1.0" is no change if 1 is saved. */
  const settle = useCallback(
    (studentId: string, columnId: string) => {
      const max = columns.find(({ id }) => id === columnId)?.max ?? 0;
      setEdits((old) => {
        const text = old[studentId]?.[columnId];
        if (text === undefined) return old;
        const { credits, problem } = parseCredits(text, max);
        const isUnchanged =
          !problem && credits === (saved[studentId]?.[columnId] ?? null);
        return isUnchanged ? setCell(old, studentId, columnId, undefined) : old;
      });
    },
    [columns, saved],
  );

  /** Returns false if the clipboard holds a single cell only. */
  const paste = useCallback(
    (
      text: string,
      studentIds: readonly string[],
      start: { row: number; column: number },
    ) => {
      const block = parseClipboard(text);
      if (block.length === 1 && block[0].length === 1) return false;
      const columnIds = columns.map(({ id }) => id);
      const result = pasteBlock(edits, block, studentIds, columnIds, start);
      setEdits(result.edits);
      setPasted({
        before: edits,
        message: [
          `Filled ${plural(result.filled, "cell")}.`,
          result.empty > 0 &&
            `Skipped ${plural(result.empty, "empty cell")}: what was there stays.`,
          result.outside > 0 &&
            `${plural(result.outside, "value")} did not fit into the table.`,
        ]
          .filter(Boolean)
          .join(" "),
      });
      return true;
    },
    [columns, edits],
  );

  const undoPaste = useCallback(() => {
    if (!pasted) return;
    setEdits(pasted.before);
    setPasted(undefined);
  }, [pasted]);

  const discard = useCallback(() => {
    setEdits({});
    setFailure(undefined);
    setPasted(undefined);
  }, []);

  /** Sends the changed cells; what fails stays in the table. */
  const saveAll = useCallback(async () => {
    if (isSaving || changes.length === 0) return;
    const calls = toCalls(changes, STUDENTS_PER_CALL);
    const allStudents = calls.reduce((sum, call) => sum + call.length, 0);
    let savedStudents = 0;
    setSaving(true);
    setFailure(undefined);
    setPasted(undefined);
    try {
      for (const gradings of calls) {
        const { saveGradings } = await save({ assessmentId, gradings });
        setSaved((old) => ({ ...old, ...storedCredits(saveGradings) }));
        setEdits((old) => withoutSaved(old, columns, gradings));
        savedStudents += gradings.length;
      }
      toast.success(`${plural(changes.length, "change")} saved`);
    } catch (error) {
      const { message } = toRequestError(error);
      setFailure({ message, savedStudents, allStudents });
    } finally {
      setSaving(false);
    }
  }, [assessmentId, changes, columns, isSaving, save]);

  /** After the stored credits were loaded again; keeps what was typed. */
  const replaceSaved = useCallback((gradings: readonly StoredGrading[]) => {
    setSaved(storedCredits(gradings));
    setFailure(undefined);
  }, []);

  const summaryOf = useCallback(
    (studentId: string) =>
      summarize(columns, required, saved[studentId], edits[studentId]),
    [columns, required, saved, edits],
  );

  const textOf = (studentId: string, columnId: string) =>
    cellText(saved[studentId], edits[studentId], columnId);

  return {
    groups,
    columns,
    required,
    saved,
    edits,
    changes,
    invalid,
    isSaving,
    failure,
    pasted,
    edit,
    settle,
    paste,
    undoPaste,
    discard,
    saveAll,
    replaceSaved,
    summaryOf,
    textOf,
  };
}
