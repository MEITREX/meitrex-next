package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

class TeachingScenario {
    private val app = Meitrex.shared
    private val lecturer = app.signIn("lecturer", "course-creator")
    private val tutor = app.signIn("tutor")
    private val student = app.signIn("student")
    private val classmate = app.signIn("classmate")

    @Test
    fun `students hand in files and are graded, and help each other in the forum`() {
        val courseId = lecturer.createCourse("Software Design")
        val chapterId = lecturer.createChapter(courseId, 1)
        student.join(courseId)
        classmate.join(courseId)
        lecturer.run(
            "mutation(\$input: CourseMembershipInput!) { createMembership(input: \$input) { role } }",
            "input" to mapOf("userId" to tutor.id, "courseId" to courseId, "role" to "TUTOR"),
        )

        val leaving = lecturer.send("mutation(\$id: UUID!) { leaveCourse(courseId: \$id) { role } }", "id" to courseId)
        assertThat(leaving.text("/errors/0/extensions/code")).isEqualTo("LAST_ADMINISTRATOR")

        // the lecturer sets an exercise with a sheet
        val exercise = lecturer.run(
            """mutation(${'$'}assessment: CreateAssessmentInput!, ${'$'}end: DateTime!) {
                 createSubmissionAssessment(assessmentInput: ${'$'}assessment, submissionExerciseInput: {endDate: ${'$'}end}) { id }
               }""",
            "assessment" to assessment(chapterId, "Design a library", "SUBMISSION"), "end" to daysFromNow(7),
        ).uuid("/createSubmissionAssessment/id")
        val task = lecturer.run(
            """mutation(${'$'}id: UUID!, ${'$'}item: CreateItemInput!) {
                 mutateSubmission(assessmentId: ${'$'}id) {
                   addTask(assessmentId: ${'$'}id, submissionInput: {number: 1, name: "Class diagram", maxScore: 10}, item: ${'$'}item) { modifiedTask { itemId } }
                 }
               }""",
            "id" to exercise, "item" to item("Design", "CREATE"),
        ).uuid("/mutateSubmission/addTask/modifiedTask/itemId")
        lecturer.uploadFile("mutation(\$id: UUID!, \$size: Float!) { createExerciseFile(name: \"sheet.pdf\", assessmentId: \$id, fileSize: \$size) { id uploadUrl } }", "id" to exercise)

        // the student hands in a solution, which classmates cannot see
        val solution = student.run(
            "mutation(\$course: UUID!, \$id: UUID!) { uploadSolution(solution: {courseId: \$course, submissionExerciseId: \$id}) { id } }",
            "course" to courseId, "id" to exercise,
        ).uuid("/uploadSolution/id")
        student.uploadFile(
            "mutation(\$id: UUID!, \$solution: UUID!, \$size: Float!) { createSolutionFile(name: \"answer.pdf\", solutionId: \$solution, assessmentId: \$id, fileSize: \$size) { id uploadUrl } }",
            "id" to exercise, "solution" to solution,
        )
        val seenByStudent = student.exercise(exercise)
        assertThat(Storage.download(seenByStudent.text("/files/0/downloadUrl"))).isEqualTo(PDF)
        assertThat(seenByStudent.list("/solutions")).hasSize(1)
        assertThat(classmate.exercise(exercise).list("/solutions")).isEmpty()

        // the lecturer reads it and gives 8 of 10 points
        val handedIn = lecturer.run(
            "query(\$id: UUID!) { submissionExerciseForLecturer(assessmentId: \$id) { solutions { id userId userName files { downloadUrl } } } }", "id" to exercise,
        ).at("/submissionExerciseForLecturer/solutions/0")
        assertThat(handedIn.uuid("/userId")).isEqualTo(student.id)
        assertThat(handedIn.text("/userName")).isEqualTo(student.person.userName)
        assertThat(Storage.download(handedIn.text("/files/0/downloadUrl"))).isEqualTo(PDF)
        lecturer.run(
            "mutation(\$input: InputResult!) { updateResult(result: \$input) { status } }",
            "input" to mapOf(
                "id" to solution, "assessmentId" to exercise, "courseId" to courseId, "status" to "passed", "results" to listOf(mapOf("itemId" to task, "score" to 8)),
            ),
        )
        app.settle()
        assertThat(student.exercise(exercise).at("/solutions/0/result/results/0/score").asInt()).isEqualTo(8)
        val progress = student.run("query(\$id: UUID!) { contentsByIds(ids: [\$id]) { userProgressData { isLearned log { correctness } } } }", "id" to exercise)
        assertThat(progress.at("/contentsByIds/0/userProgressData/isLearned").asBoolean()).isTrue()
        assertThat(progress.at("/contentsByIds/0/userProgressData/log/0/correctness").asDouble()).isEqualTo(0.8)
        val afterExercise = student.experience()
        assertThat(afterExercise).isPositive()

        // a question in the forum, two answers, one of them accepted
        val forum = student.run("query(\$id: UUID!) { forumByCourseId(id: \$id) { id } }", "id" to courseId).uuid("/forumByCourseId/id")
        val thread = student.run(
            """mutation(${'$'}forum: UUID!, ${'$'}content: UUID!) { createQuestionThread(thread: {
                 forumId: ${'$'}forum, title: "Association or aggregation?", question: {content: "When do I use which?"}, threadContentReference: {contentId: ${'$'}content}
               }) { id } }""",
            "forum" to forum, "content" to exercise,
        ).uuid("/createQuestionThread/id")
        val wrong = classmate.reply(thread, "Always aggregation.")
        val right = classmate.reply(thread, "Aggregation if the parts belong to a whole.")
        assertThat(classmate.refusal(ACCEPT, "id" to right)).isEqualTo("ForumPermissionException")
        student.run(ACCEPT, "id" to right)
        tutor.run("mutation(\$id: UUID!) { deletePost(postId: \$id) { id } }", "id" to wrong)
        app.settle()
        val found = classmate.run("query(\$id: UUID!) { threadsByContentId(id: \$id) { id numberOfPosts ... on QuestionThread { selectedAnswer { id authorId } } } }", "id" to exercise)
            .list("/threadsByContentId").single()
        assertThat(found.uuid("/id")).isEqualTo(thread)
        assertThat(found.uuid("/selectedAnswer/id")).isEqualTo(right)
        assertThat(classmate.experience()).isEqualTo(ANSWER_ACCEPTED)
        assertThat(student.experience()).isEqualTo(afterExercise + FORUM_POST)

        // when the course is deleted, no module keeps anything of it, and what users earned stays
        val traces = listOf(courseId, chapterId, exercise, task, thread)
        assertThat(rowsWith(traces)).isNotEmpty()
        lecturer.run("mutation(\$id: UUID!) { deleteCourse(id: \$id) }", "id" to courseId)
        app.settle()
        assertThat(rowsWith(traces)).isEmpty()
        assertThat(classmate.experience()).isEqualTo(ANSWER_ACCEPTED)
    }

    @Test
    fun `a tutor grades an exercise sheet bit by bit and corrects the grade`() {
        val courseId = lecturer.createCourse("Theory")
        val chapterId = lecturer.createChapter(courseId, 1)
        fun exercise(credits: Int, vararg parts: Int) = mapOf(
            "itemId" to UUID.randomUUID(), "totalExerciseCredits" to credits,
            "subexercises" to parts.map { mapOf("itemId" to UUID.randomUUID(), "parentExerciseId" to UUID.randomUUID(), "totalSubexerciseCredits" to it) },
        )
        val sheet = lecturer.run(
            """mutation(${'$'}assessment: CreateAssessmentInput!, ${'$'}assignment: CreateAssignmentInput!) {
                 createAssignmentAssessment(assessmentInput: ${'$'}assessment, assignmentInput: ${'$'}assignment) { id }
               }""",
            "assessment" to assessment(chapterId, "Sheet 1", "ASSIGNMENT"),
            "assignment" to mapOf("assignmentType" to "EXERCISE_SHEET", "exercises" to listOf(exercise(10), exercise(10, 6, 4))),
        ).uuid("/createAssignmentAssessment/id")
        student.join(courseId)
        lecturer.run(
            "mutation(\$input: CourseMembershipInput!) { createMembership(input: \$input) { role } }",
            "input" to mapOf("userId" to tutor.id, "courseId" to courseId, "role" to "TUTOR"),
        )
        val (first, second) = tutor.run(
            "query(\$id: UUID!) { findAssignmentsByAssessmentIds(assessmentIds: [\$id]) { exercises { itemId subexercises { itemId } } } }", "id" to sheet,
        ).list("/findAssignmentsByAssessmentIds/0/exercises")
        val whole = first.uuid("/itemId")
        val (partA, partB) = second.list("/subexercises").map { it.uuid("/itemId") }

        fun gradings(vararg credits: Pair<UUID, Int?>) = listOf(
            mapOf("studentId" to student.id, "items" to credits.map { (item, achieved) -> mapOf("itemId" to item, "achievedCredits" to achieved) }),
        )
        fun grade(vararg credits: Pair<UUID, Int?>) =
            tutor.run(SAVE_GRADINGS, "id" to sheet, "gradings" to gradings(*credits)).at("/saveGradings/0").also { app.settle() }
        fun progress() = student.run("query(\$id: UUID!) { contentsByIds(ids: [\$id]) { userProgressData { isLearned log { correctness } } } }", "id" to sheet)
            .at("/contentsByIds/0/userProgressData")
        fun attempts() = progress().list("/log").map { it.at("/correctness").asDouble() }

        // as long as something is missing, the student has no result
        assertThat(grade(whole to 1, partA to 3).at("/achievedCredits").isNull).isTrue()
        assertThat(attempts()).isEmpty()
        assertThat(grade(partB to 0).at("/achievedCredits").asDouble()).isEqualTo(4.0)
        assertThat(attempts()).containsExactly(0.2)
        assertThat(progress().at("/isLearned").asBoolean()).isFalse()

        // a mistake is corrected, and saving the same again is no new attempt
        assertThat(grade(whole to 9, partB to 2).at("/achievedCredits").asDouble()).isEqualTo(14.0)
        assertThat(attempts().first()).isEqualTo(0.7)
        assertThat(progress().at("/isLearned").asBoolean()).isTrue()
        val before = attempts() to student.experience()
        grade(whole to 9)
        assertThat(attempts() to student.experience()).isEqualTo(before)
        val grading = tutor.run(
            "query(\$id: UUID!) { getGradingsForAssignment(assessmentId: \$id) { studentId achievedCredits exerciseGradings { achievedCredits } } }", "id" to sheet,
        ).list("/getGradingsForAssignment").single()
        assertThat(grading.uuid("/studentId")).isEqualTo(student.id)
        assertThat(grading.list("/exerciseGradings").map { it.at("/achievedCredits").asDouble() }).containsExactlyInAnyOrder(9.0, 5.0)

        // impossible credits and people from elsewhere change nothing
        assertThat(tutor.refusal(SAVE_GRADINGS, "id" to sheet, "gradings" to gradings(whole to 11))).isEqualTo("InvalidInputException")
        assertThat(tutor.refusal(SAVE_GRADINGS, "id" to sheet, "gradings" to listOf(mapOf("studentId" to classmate.id, "items" to emptyList<Any>())))).isEqualTo("InvalidInputException")
        assertThat(student.refusal(SAVE_GRADINGS, "id" to sheet, "gradings" to gradings(whole to 10))).isEqualTo("NoAccessToCourseException")
        assertThat(attempts() to student.experience()).isEqualTo(before)
    }

    @Test
    fun `a deleted quiz or card set leaves nothing behind in any module`() {
        val courseId = lecturer.createCourse("Tidy course")
        val chapterId = lecturer.createChapter(courseId, 1)
        val quiz = lecturer.createQuiz(chapterId, "Quiz", questions = 1, skill = "Skill of the quiz")
        val question = lecturer.addQuestion(quiz, "Another question", "Skill of the quiz")
        val set = lecturer.createFlashcards(chapterId, "Cards", cards = 1, skill = "Skill of the cards")
        val card = lecturer.cardsOf(set).single()
        lecturer.createStage(lecturer.createSection(chapterId, "Section"), listOf(quiz, set))
        val skills = lecturer.run("query(\$id: UUID!) { coursesByIds(ids: [\$id]) { skills { id skillName } } }", "id" to courseId)
            .list("/coursesByIds/0/skills").associate { it.text("/skillName") to it.uuid("/id") }
        student.join(courseId)
        student.answerQuiz(quiz)
        student.learnFlashcards(set)
        app.settle()

        val ofQuiz = listOf(quiz, question, skills.getValue("Skill of the quiz"))
        val ofCards = listOf(set, card, skills.getValue("Skill of the cards"))
        assertThat(rowsWith(ofQuiz)).anyMatch { it.startsWith("skilllevel.") }
        lecturer.run("mutation(\$id: UUID!) { deleteQuiz(assessmentId: \$id) }", "id" to quiz)
        app.settle()
        assertThat(rowsWith(ofQuiz)).isEmpty()
        assertThat(rowsWith(ofCards)).anyMatch { it.startsWith("skilllevel.") }
        lecturer.run("mutation(\$id: UUID!) { deleteFlashcardSet(assessmentId: \$id) }", "id" to set)
        app.settle()
        assertThat(rowsWith(ofCards)).isEmpty()
        assertThat(lecturer.run("query(\$id: UUID!) { contentsByCourseIds(courseIds: [\$id]) { id } }", "id" to courseId).list("/contentsByCourseIds/0")).isEmpty()
    }

    private fun Client.exercise(id: UUID) = run(
        """query(${'$'}id: UUID!) { submissionExerciseByUser(assessmentId: ${'$'}id) {
             files { downloadUrl } solutions { id result { status results { itemId score } } } } }""",
        "id" to id,
    )["submissionExerciseByUser"]

    private fun Client.reply(threadId: UUID, text: String) =
        run("mutation(\$id: UUID!, \$text: String!) { addPost(post: {threadId: \$id, content: \$text}) { id } }", "id" to threadId, "text" to text).uuid("/addPost/id")

    /** Tables and columns of all modules in which one of [ids] still stands. */
    private fun rowsWith(ids: List<UUID>): List<String> = app.jdbc.query(
        """select table_schema, table_name, column_name from information_schema.columns
           where udt_name = 'uuid' and table_schema not in ('information_schema', 'pg_catalog')""",
    ) { row, _ -> Triple(row.getString(1), row.getString(2), row.getString(3)) }
        .filter { (schema, table, column) ->
            app.jdbc.queryForObject("select exists(select from \"$schema\".\"$table\" where \"$column\" in (${ids.joinToString { "'$it'" }}))", Boolean::class.java)!!
        }.map { (schema, table, column) -> "$schema.$table.$column" } - KEPT_ON_PURPOSE

    private companion object {
        /** For three days, so that no notification about something that is gone arrives late. */
        const val KEPT_ON_PURPOSE = "notification.withdrawal.key"

        const val SAVE_GRADINGS = "mutation(\$id: UUID!, \$gradings: [GradingInput!]!) { saveGradings(assessmentId: \$id, gradings: \$gradings) { achievedCredits } }"
        const val ACCEPT = "mutation(\$id: UUID!) { selectAnswer(postId: \$id) { id } }"
        const val ANSWER_ACCEPTED = 80
        const val FORUM_POST = 20
    }
}
