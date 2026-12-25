import type { useStageRequestsCreateMutation } from "@/__generated__/useStageRequestsCreateMutation.graphql";
import type { useStageRequestsDeleteMutation } from "@/__generated__/useStageRequestsDeleteMutation.graphql";
import type { useStageRequestsOrderMutation } from "@/__generated__/useStageRequestsOrderMutation.graphql";
import type { useStageRequestsRefreshQuery } from "@/__generated__/useStageRequestsRefreshQuery.graphql";
import type { useStageRequestsSectionOrderMutation } from "@/__generated__/useStageRequestsSectionOrderMutation.graphql";
import type { useStageRequestsUpdateMutation } from "@/__generated__/useStageRequestsUpdateMutation.graphql";
import { useRequest } from "@/src/request";
import { fetchQuery, graphql, useRelayEnvironment } from "react-relay";
import type { Environment } from "relay-runtime";
import type { StageInfo } from "./stages";

graphql`
  fragment useStageRequestsStage on Stage {
    id
    position
    requiredContents {
      id
    }
    optionalContents {
      id
    }
  }
`;

/** Changes of sections and stages. All of them can fail with an error. */
export function useStageRequests() {
  const environment = useRelayEnvironment();
  const [create, isCreating] = useRequest<useStageRequestsCreateMutation>(
    graphql`
      mutation useStageRequestsCreateMutation($sectionId: UUID!) {
        mutateSection(sectionId: $sectionId) {
          createStage(input: { requiredContents: [], optionalContents: [] }) {
            id
            ...useStageRequestsStage @relay(mask: false)
          }
        }
      }
    `,
  );
  const [update, isUpdating] = useRequest<useStageRequestsUpdateMutation>(
    graphql`
      mutation useStageRequestsUpdateMutation(
        $sectionId: UUID!
        $stage: UpdateStageInput!
      ) {
        mutateSection(sectionId: $sectionId) {
          updateStage(input: $stage) {
            ...useStageRequestsStage @relay(mask: false)
          }
        }
      }
    `,
  );
  const [order, isOrdering] = useRequest<useStageRequestsOrderMutation>(graphql`
    mutation useStageRequestsOrderMutation(
      $sectionId: UUID!
      $stageIds: [UUID!]!
    ) {
      mutateSection(sectionId: $sectionId) {
        updateStageOrder(stages: $stageIds) {
          id
          stages {
            id
            position
          }
        }
      }
    }
  `);
  const [orderSections, isOrderingSections] =
    useRequest<useStageRequestsSectionOrderMutation>(graphql`
      mutation useStageRequestsSectionOrderMutation(
        $chapterId: UUID!
        $sectionIds: [UUID!]!
      ) {
        updateSectionOrder(chapterId: $chapterId, sectionIds: $sectionIds) {
          id
          sections {
            id
          }
        }
      }
    `);
  const [remove, isRemoving] = useRequest<useStageRequestsDeleteMutation>(
    graphql`
      mutation useStageRequestsDeleteMutation(
        $sectionId: UUID!
        $stageId: UUID!
      ) {
        mutateSection(sectionId: $sectionId) {
          deleteStage(id: $stageId)
        }
      }
    `,
  );

  return {
    isBusy:
      isCreating ||
      isUpdating ||
      isOrdering ||
      isOrderingSections ||
      isRemoving,

    /** Returns the id of the new stage at the end of the section. */
    async createStage(sectionId: string) {
      const { mutateSection } = await create({ sectionId }, (store, data) => {
        const section = store.get(sectionId);
        const stages = section?.getLinkedRecords("stages");
        const id = data?.mutateSection.createStage.id;
        const stage = id ? store.get(id) : null;
        if (!section || !stages || !stage) return;
        section.setLinkedRecords([...stages, stage], "stages");
      });
      return mutateSection.createStage.id;
    },

    saveStage: (stage: StageInfo) =>
      update({ sectionId: stage.sectionId, stage: toInput(stage) }),

    /** Puts a content at the end of another stage. */
    async moveContent(
      courseId: string,
      contentId: string,
      from: StageInfo | undefined,
      to: StageInfo,
    ) {
      const isOptional = from?.optional.includes(contentId) ?? false;
      const target = {
        ...to,
        required: isOptional ? to.required : [...to.required, contentId],
        optional: isOptional ? [...to.optional, contentId] : to.optional,
      };
      await update(
        { sectionId: to.sectionId, stage: toInput(target) },
        (store) => {
          // The server takes it out of its old stage, but does not send that.
          const old = from && store.get(from.id);
          for (const list of ["requiredContents", "optionalContents"]) {
            const contents = old?.getLinkedRecords(list);
            old?.setLinkedRecords(
              contents?.filter((x) => x?.getDataID() !== contentId) ?? [],
              list,
            );
          }
        },
      );
      if (from) refreshStages(environment, courseId);
    },

    orderSections: (chapterId: string, sectionIds: string[]) =>
      orderSections({ chapterId, sectionIds }),

    orderStages: (sectionId: string, stageIds: string[]) =>
      order({ sectionId, stageIds }),

    deleteStage: (sectionId: string, stageId: string) =>
      remove({ sectionId, stageId }, (store) => {
        const section = store.get(sectionId);
        const stages = section?.getLinkedRecords("stages");
        section?.setLinkedRecords(
          stages?.filter((stage) => stage?.getDataID() !== stageId) ?? [],
          "stages",
        );
      }),
  };
}

const toInput = ({ id, required, optional }: StageInfo) => ({
  id,
  requiredContents: required,
  optionalContents: optional,
});

/** Loads all stages again, as others may have changed them as well. */
function refreshStages(environment: Environment, courseId: string) {
  fetchQuery<useStageRequestsRefreshQuery>(
    environment,
    graphql`
      query useStageRequestsRefreshQuery($courseId: UUID!) {
        coursesByIds(ids: [$courseId]) {
          id
          chapters {
            elements {
              id
              sections {
                id
                name
                stages {
                  ...useStageRequestsStage @relay(mask: false)
                }
              }
            }
          }
        }
      }
    `,
    { courseId },
  ).subscribe({ error: console.error });
}
