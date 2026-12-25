import type { pageScoreboardQuery } from "@/__generated__/pageScoreboardQuery.graphql";
import { FeatureRoute } from "@/components/gamification-guard/FeatureRoute";
import { LeaderboardRows } from "@/components/leaderboard/LeaderboardRows";
import { rank } from "@/components/leaderboard/ranking";
import { EmptyState } from "@/components/ui/EmptyState";
import { DELETED_USER_NAME } from "@/src/deletedUser";
import { publicName } from "@/src/publicName";
import { TablePagination, TextField } from "@mui/material";
import { useParams } from "@/src/navigation";
import { useDeferredValue, useMemo, useState } from "react";
import { graphql, useLazyLoadQuery } from "react-relay";

const PAGE_SIZES = [10, 25, 100];

export default function ScoreboardPage() {
  const { courseId } = useParams<{ courseId: string }>();

  return (
    <FeatureRoute feature="scoreboard" courseId={courseId}>
      <Scoreboard courseId={courseId} />
    </FeatureRoute>
  );
}

function Scoreboard({ courseId }: { courseId: string }) {
  const [page, setPage] = useState(0);
  const [rowsPerPage, setRowsPerPage] = useState(PAGE_SIZES[0]);
  const [search, setSearch] = useState("");
  const searchTerm = useDeferredValue(search).trim().toLowerCase();

  const { scoreboard, currentUserInfo } = useLazyLoadQuery<pageScoreboardQuery>(
    graphql`
      query pageScoreboardQuery($courseId: UUID!) {
        scoreboard(courseId: $courseId) {
          userId
          user {
            id
            userName
            nickname
          }
          powerScore
        }
        currentUserInfo {
          id
        }
      }
    `,
    { courseId },
  );

  const ranking = useMemo(
    () =>
      rank(
        scoreboard.map(({ userId, user, powerScore }) => ({
          userId,
          name: user ? publicName(user) : DELETED_USER_NAME,
          isDeleted: !user,
          score: powerScore,
        })),
      ),
    [scoreboard],
  );
  const found = ranking.filter(({ name }) =>
    name.toLowerCase().includes(searchTerm),
  );

  return (
    <div className="mx-auto max-w-3xl">
      <h2 className="text-[19px]/6 font-medium">Scoreboard</h2>
      <p className="mb-4 text-fg-muted">Power scores of the course members</p>
      {ranking.length === 0 ? (
        <EmptyState title="No scores yet">
          Power scores appear once somebody has worked on the course.
        </EmptyState>
      ) : (
        <>
          <TextField
            type="search"
            size="small"
            fullWidth
            label="Search by name"
            value={search}
            onChange={(event) => {
              setSearch(event.target.value);
              setPage(0);
            }}
            sx={{ mb: 2 }}
          />
          {found.length === 0 ? (
            <EmptyState title="Nobody found" />
          ) : (
            <LeaderboardRows
              ranking={found.slice(
                page * rowsPerPage,
                (page + 1) * rowsPerPage,
              )}
              highlightUserId={currentUserInfo.id}
              unit="power"
              showsGaps={false}
            />
          )}
          {found.length > PAGE_SIZES[0] && (
            <TablePagination
              component="div"
              count={found.length}
              page={page}
              rowsPerPage={rowsPerPage}
              rowsPerPageOptions={PAGE_SIZES}
              labelRowsPerPage="Per page"
              onPageChange={(_, newPage) => setPage(newPage)}
              onRowsPerPageChange={(event) => {
                setRowsPerPage(Number(event.target.value));
                setPage(0);
              }}
            />
          )}
        </>
      )}
    </div>
  );
}
