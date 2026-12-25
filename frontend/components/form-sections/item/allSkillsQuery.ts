import { graphql } from "react-relay";

/** The skills of a course, for every form that assigns skills to an item. */
export const AllSkillQuery = graphql`
  query allSkillsQuery($courseId: UUID!) {
    coursesByIds(ids: [$courseId]) {
      ...ItemFormSectionNewAllSkillsFragment
    }
  }
`;
