package de.unistuttgart.iste.meitrex.scenario

import graphql.schema.GraphQLEnumType
import graphql.schema.GraphQLFieldDefinition
import graphql.schema.GraphQLFieldsContainer
import graphql.schema.GraphQLInputObjectType
import graphql.schema.GraphQLList
import graphql.schema.GraphQLNonNull
import graphql.schema.GraphQLObjectType
import graphql.schema.GraphQLScalarType
import graphql.schema.GraphQLType
import graphql.schema.GraphQLTypeUtil
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.SoftAssertions
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.MethodOrderer
import org.junit.jupiter.api.Order
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance
import org.junit.jupiter.api.TestMethodOrder
import org.springframework.graphql.execution.GraphQlSource
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.util.UUID

/**
 * Tries every operation of the schema with the wrong person. A new operation makes the last test fail until it is listed
 * here, so nobody can forget to say who may use it.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation::class)
class AccessScenario {
    private val app = Meitrex.shared
    private val lecturer = app.signIn("lecturer", "course-creator")
    private val student = app.signIn("student")

    /** Is a tutor too, but of another course. */
    private val outsider = app.signIn("outsider")
    private val tutor = app.signIn("tutor")
    private val newcomers = List(2) { SignIn.person("newcomer") }

    private lateinit var course: UUID
    private lateinit var chapter: UUID
    private lateinit var section: UUID
    private lateinit var stage: UUID
    private lateinit var record: UUID
    private lateinit var media: UUID
    private lateinit var quiz: UUID
    private lateinit var question: UUID
    private lateinit var cards: UUID
    private lateinit var card: UUID
    private lateinit var submission: UUID
    private lateinit var task: UUID
    private lateinit var exerciseFile: UUID
    private lateinit var solution: UUID
    private lateinit var solutionFile: UUID
    private lateinit var assignment: UUID
    private lateinit var uml: UUID
    private lateinit var umlSolution: UUID
    private lateinit var programming: UUID
    private lateinit var repository: UUID
    private lateinit var participation: UUID

    /** With the AI tutor; the lecturer's. */
    private val chat = UUID.randomUUID()
    private val turn = UUID.randomUUID()
    private lateinit var forum: UUID
    private lateinit var thread: UUID
    private lateinit var post: UUID

    @BeforeAll
    fun prepareCourseWithEverything() {
        course = lecturer.createCourse("Everything")
        chapter = lecturer.createChapter(course, 1)
        section = lecturer.createSection(chapter, "Section")
        record = lecturer.uploadPdf("file.pdf")
        media = lecturer.createMediaContent(chapter, "File", listOf(record))
        quiz = lecturer.createQuiz(chapter, "Quiz", questions = 1)
        question = lecturer.run("""{ findQuizzesByAssessmentIds(assessmentIds: ["$quiz"]) { questionPool { itemId } } }""")
            .uuid("/findQuizzesByAssessmentIds/0/questionPool/0/itemId")
        cards = lecturer.createFlashcards(chapter, "Cards", cards = 1)
        card = lecturer.run("""{ findFlashcardSetsByAssessmentIds(assessmentIds: ["$cards"]) { flashcards { itemId } } }""")
            .uuid("/findFlashcardSetsByAssessmentIds/0/flashcards/0/itemId")
        stage = lecturer.createStage(section, listOf(media))
        submission = lecturer.create("createSubmissionAssessment(assessmentInput: ${assessment("SUBMISSION")}, submissionExerciseInput: {endDate: \"$SOON\"}) { id }")
        task = lecturer.run(
            """mutation { mutateSubmission(assessmentId: "$submission") { addTask(assessmentId: "$submission",
               submissionInput: {number: 1, name: "Task", maxScore: 10}, item: {associatedSkills: [], associatedBloomLevels: [APPLY]}) { modifiedTask { itemId } } } }""",
        ).uuid("/mutateSubmission/addTask/modifiedTask/itemId")
        exerciseFile = lecturer.create("""createExerciseFile(name: "task.pdf", assessmentId: "$submission", fileSize: 10) { id }""")
        assignment = lecturer.create("createAssignmentAssessment(assessmentInput: ${assessment("ASSIGNMENT")}, assignmentInput: {assignmentType: EXERCISE_SHEET, totalCredits: 10, exercises: []}) { id }")
        uml = lecturer.create("""createUMLAssessment(assessmentInput: ${assessment("UML_EXERCISE")}, createUmlExerciseInput: {description: "Draw", totalPoints: 10, courseId: "$course", tutorSolution: {diagramCode: "secret"}}) { id }""")
        val language = lecturer.run("{ programmingLanguageTemplates { id } }").text("/programmingLanguageTemplates/0/id")
        programming = lecturer.create("createProgrammingAssessment(assessmentInput: ${assessment("ASSIGNMENT")}, input: {shortName: \"sorting\", languageTemplate: \"$language\", totalCredits: 10}) { id }")
        repository = lecturer.run("""{ findAssignmentsByAssessmentIds(assessmentIds: ["$programming"]) { programmingExercise { setup { repositories { id } } } } }""")
            .uuid("/findAssignmentsByAssessmentIds/0/programmingExercise/setup/repositories/0/id")
        participation = lecturer.create("""startProgrammingExercise(assessmentId: "$programming") { id }""")

        student.join(course)
        lecturer.makeTutor(tutor, course)
        val colleague = app.signIn("colleague", "course-creator")
        colleague.makeTutor(outsider, colleague.createCourse("Elsewhere"))
        umlSolution = student.run("""mutation { mutateUmlExercise(assessmentId: "$uml") { createUmlSolution(studentId: "${student.id}", createFromPrevious: false) { id } } }""")
            .uuid("/mutateUmlExercise/createUmlSolution/id")
        app.jdbc.update("insert into ai.chat (id, user_id, title) values (?, ?, 'Mine')", chat, lecturer.id)
        app.jdbc.update("insert into ai.chat_turn (id, chat_id, user_id, position, question, status) values (?, ?, ?, 0, 'Why?', 'COMPLETED')", turn, chat, lecturer.id)
        solution = student.create("""uploadSolution(solution: {courseId: "$course", submissionExerciseId: "$submission"}) { id }""")
        solutionFile = student.create("""createSolutionFile(name: "answer.pdf", solutionId: "$solution", assessmentId: "$submission", fileSize: 10) { id }""")
        forum = student.run("""{ forumByCourseId(id: "$course") { id } }""").uuid("/forumByCourseId/id")
        val question = lecturer.run("""mutation { createQuestionThread(thread: {forumId: "$forum", title: "Why?", question: {content: "Why?"}}) { id question { id } } }""")
        thread = question.uuid("/createQuestionThread/id")
        post = question.uuid("/createQuestionThread/question/id")
        app.settle()
    }

    private fun Client.makeTutor(person: Client, courseId: UUID) =
        run("""mutation { createMembership(input: {userId: "${person.id}", courseId: "$courseId", role: TUTOR}) { role } }""")

    private fun Client.create(mutation: String): UUID = run("mutation { $mutation }").first().uuid("/id")

    private fun assessment(type: String) = """{metadata: ${metadata(type)}, assessmentMetadata: {skillPoints: 1, skillTypes: [APPLY], initialLearningInterval: 1}}"""

    private fun metadata(type: String) = """{name: "New", type: $type, suggestedDate: "$SOON", rewardPoints: 1, chapterId: "$chapter"}"""

    /** Operations for everybody who teaches the course. */
    private fun forTutors() = listOf(
        """{ submissionExerciseForLecturer(assessmentId: "$submission") { endDate solutions { id files { downloadUrl } } } }""",
        """mutation { updateResult(result: {id: "$solution", assessmentId: "$submission", courseId: "$course", status: pending, results: [{itemId: "$task", score: null}]}) { id } }""",
        """mutation { updateResult(result: {id: "$solution", assessmentId: "$submission", courseId: "$course", status: passed, results: [{itemId: "$task", score: 10}]}) { id } }""",
        """mutation { retryAiProcessing(mediaRecordId: "$record") { state } }""",
        """mutation { logQuizCompleted(input: {quizId: "$quiz", completedQuestions: []}) { success } }""",
        """mutation { saveGradings(assessmentId: "$assignment", gradings: [{studentId: "${student.id}", achievedCredits: 9}]) { achievedCredits } }""",
        """mutation { logAssignmentCompleted(input: {assessmentId: "$assignment", studentId: "${student.id}", achievedCredits: 10, completedExercises: []}) { success } }""",
        """mutation { gitCredential(repositoryId: "$repository") { token } }""",
        """mutation { requestProgrammingBuild(repositoryId: "$repository") { id } }""",
        """{ getGradingsForAssignment(assessmentId: "$assignment") { studentId } }""",
        """{ programmingParticipation(id: "$participation") { userId submissions { commitSha } } }""",
        """{ aiProcessingProblems(courseId: "$course") { name } }""",
        """{ findUserInfos(ids: ["${student.id}", "${lecturer.id}"]) { firstName } }""",
        """{ coursesByIds(ids: ["$course"]) { memberships { userId } } }""",
        """{ contentsByIds(ids: ["$quiz"]) { progressDataForUser(userId: "${lecturer.id}") { isLearned } } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { gradeSolution(solutionId: "$umlSolution", points: 1, comment: "Good") { id } } }""",
    )

    /** Operations for administrators of the course, the destructive ones last. */
    private fun forAdministrators() = listOf(
        """mutation { createSubmissionAssessment(assessmentInput: ${assessment("SUBMISSION")}, submissionExerciseInput: {endDate: "$SOON"}) { id } }""",
        """mutation { mutateSubmission(assessmentId: "$submission") { mutateSubmission(assessmentId: "$submission", input: {endDate: "$SOON"}) { endDate } } }""",
        """mutation { createExerciseFile(name: "mine.pdf", assessmentId: "$submission", fileSize: 10) { id } }""",
        """mutation { deleteExerciseFile(fileId: "$exerciseFile", assessmentId: "$submission") { id } }""",
        """mutation { mutateSubmission(assessmentId: "$submission") { removeTask(itemId: "$task") { assessmentId } } }""",
        """mutation { updateCourse(input: {id: "$course", title: "Everything", description: "", startDate: "$PAST", endDate: "$SOON", published: true}) { id } }""",
        """mutation { createChapter(input: {courseId: "$course", title: "Mine", description: "", number: 9, startDate: "$PAST", endDate: "$SOON"}) { id } }""",
        """mutation { updateChapter(input: {id: "$chapter", title: "Mine", description: "", number: 1, startDate: "$PAST", endDate: "$SOON"}) { id } }""",
        """mutation { createMembership(input: {userId: "${newcomers[0].id}", courseId: "$course", role: TUTOR}) { role } }""",
        """mutation { addCourseMembers(courseId: "$course", users: ["${newcomers[1].userName.uppercase()}", "nobody"], role: STUDENT) { added { user { userName } } notFound } }""",
        """mutation { updateMembership(input: {userId: "${student.id}", courseId: "$course", role: STUDENT}) { role } }""",
        """mutation { updateSectionOrder(chapterId: "$chapter", sectionIds: ["$section"]) { id sections { id } } }""",
        """mutation { createSection(input: {chapterId: "$chapter", name: "Mine"}) { id } }""",
        """mutation { mutateSection(sectionId: "$section") { updateSectionName(name: "Mine") { id } } }""",
        """mutation { mutateSection(sectionId: "$section") { updateStage(input: {id: "$stage", requiredContents: ["$media"], optionalContents: []}) { id } } }""",
        """mutation { mutateContent(contentId: "$media") { addTagToContent(tagName: "mine") { id } } }""",
        """mutation { createMediaContentAndLinkRecords(contentInput: {metadata: ${metadata("MEDIA")}}, mediaRecordIds: []) { id } }""",
        """mutation { updateMediaRecord(input: {id: "$record", name: "file.pdf", type: DOCUMENT, contentIds: ["$media"]}) { id } }""",
        """mutation { createMediaRecordUpload(id: "$record", fileSize: 10) }""",
        """mutation { confirmMediaRecordUpload(id: "$record") { id } }""",
        """mutation { setLinkedMediaRecordsForContent(contentId: "$media", mediaRecordIds: ["$record"]) { id } }""",
        """mutation { setMediaRecordsForCourse(courseId: "$course", mediaRecordIds: ["$record"]) { id } }""",
        """mutation { createQuizAssessment(assessmentInput: ${assessment("QUIZ")}, quizInput: {requiredCorrectAnswers: 1, questionPoolingMode: ORDERED}) { id } }""",
        """mutation { mutateQuiz(assessmentId: "$quiz") { setRequiredCorrectAnswers(requiredCorrectAnswers: 1) { assessmentId } } }""",
        """mutation { createFlashcardSetAssessment(assessmentInput: ${assessment("FLASHCARDS")}, flashcardSetInput: {flashcards: []}) { id } }""",
        """mutation { mutateFlashcardSet(assessmentId: "$cards") { deleteFlashcard(id: "$card") } }""",
        """mutation { createAssignmentAssessment(assessmentInput: ${assessment("ASSIGNMENT")}, assignmentInput: {assignmentType: EXERCISE_SHEET, totalCredits: 0, exercises: []}) { id } }""",
        """mutation { updateAssignment(assessmentId: "$assignment", input: {requiredPercentage: 0.4}) { assessmentId } }""",
        """mutation { mutateAssignment(assessmentId: "$assignment") { createExercise(input: {itemId: "${UUID.randomUUID()}", totalExerciseCredits: 1, subexercises: []}) { itemId } } }""",
        """mutation { createUMLAssessment(assessmentInput: ${assessment("UML_EXERCISE")}, createUmlExerciseInput: {description: "", totalPoints: 1, courseId: "$course"}) { id } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { updateUmlExercise(input: {showSolution: false}) { id } } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { updateTutorSolution(tutorSolution: {diagramCode: "secret"}) { id } } }""",
        """mutation { createProgrammingAssessment(assessmentInput: ${assessment("ASSIGNMENT")}, input: {shortName: "mine", languageTemplate: "java", totalCredits: 1}) { id } }""",
        """mutation { updateProgrammingExercise(assessmentId: "$programming", input: {problemStatement: "Sort"}) { shortName } }""",
        """mutation { updateProgrammingTestCases(assessmentId: "$programming", input: []) { id } }""",
        """mutation { setProgrammingExtension(participationId: "$participation", dueDate: "$SOON") { id } }""",
        """mutation { rebuildProgrammingExercise(assessmentId: "$programming") }""",
        """mutation { updateSetting(key: "content.stages.inOrder", value: false, courseId: "$course") { value } }""",
        """mutation { resetSetting(key: "content.stages.inOrder", courseId: "$course") { value } }""",
        """{ adminSettings(courseId: "$course") { key } }""",
        """{ courseRewardScoresForUser(courseId: "$course", userId: "${lecturer.id}") { power { value } } }""",
        """mutation { deleteQuiz(assessmentId: "$quiz") }""",
        """mutation { deleteFlashcardSet(assessmentId: "$cards") }""",
        """mutation { mutateSection(sectionId: "$section") { deleteStage(id: "$stage") } }""",
        """mutation { mutateSection(sectionId: "$section") { deleteSection } }""",
        """mutation { mutateContent(contentId: "$media") { deleteContent } }""",
        """mutation { removeMediaRecordsFromCourse(courseId: "$course", mediaRecordIds: ["$record"]) }""",
        """mutation { removeMediaRecordsFromCourse(courseId: "$course", mediaRecordIds: ["$record"]) }""",
        """mutation { deleteMediaRecord(id: "$record") }""",
        """mutation { deleteMembership(input: {userId: "${student.id}", courseId: "$course", role: STUDENT}) { role } }""",
        """mutation { deleteChapter(id: "$chapter") }""",
        """mutation { deleteCourse(id: "$course") }""",
    )

    private fun forLecturers() = forTutors() + forAdministrators()

    /**
     * Every field of the grouped mutations, such as `mutateQuiz`, with made-up arguments: the group refuses people before
     * the arguments matter. `mutateUmlExercise` lets all members in, so its fields are listed by hand.
     */
    private fun groupedChanges(): List<String> {
        val ids = mapOf(
            "mutateAssignment" to assignment, "mutateContent" to media, "mutateFlashcardSet" to cards, "mutateQuiz" to quiz,
            "mutateSection" to section, "mutateSubmission" to submission,
        )
        return groups().filter { it.name != UML }.flatMap { group ->
            fieldsOf(group).map { field ->
                val arguments = field.arguments.joinToString { "${it.name}: ${madeUp(it.type)}" }.let { if (it.isEmpty()) "" else "($it)" }
                val selection = if (GraphQLTypeUtil.unwrapAll(field.type) is GraphQLFieldsContainer) " { __typename }" else ""
                """mutation { ${group.name}(${group.arguments.single().name}: "${ids.getValue(group.name)}") { ${field.name}$arguments$selection } }"""
            }
        }
    }

    private val schema get() = app.bean<GraphQlSource>().schema()
    private fun groups() = schema.mutationType!!.fieldDefinitions.filter { GraphQLTypeUtil.simplePrint(it.type).removeSuffix("!").endsWith("Mutation") }
    private fun fieldsOf(group: GraphQLFieldDefinition) = (GraphQLTypeUtil.unwrapAll(group.type) as GraphQLObjectType).fieldDefinitions

    /** The shortest value that the schema accepts. */
    private fun madeUp(type: GraphQLType): String = when (type) {
        is GraphQLNonNull -> madeUp(type.wrappedType)
        is GraphQLList -> madeUp(type.wrappedType).let { "[$it, $it]" }
        is GraphQLEnumType -> type.values.first().name
        is GraphQLInputObjectType -> type.fieldDefinitions.filter { it.type is GraphQLNonNull && !it.hasSetDefaultValue() }
            .joinToString(prefix = "{", postfix = "}") { "${it.name}: ${madeUp(it.type)}" }
        else -> when ((type as GraphQLScalarType).name) {
            "UUID" -> "\"${UUID.randomUUID()}\""
            "Int", "Float" -> "1"
            "Boolean" -> "true"
            "DateTime" -> "\"$SOON\""
            else -> "\"x\""
        }
    }

    /** Operations for all members of the course. */
    private fun forMembers() = listOf(
        """{ contentsByCourseIds(courseIds: ["$course"]) { id } }""",
        """{ contentsByIds(ids: ["$media"]) { id } }""",
        """{ findContentsByIds(ids: ["$media"]) { id } }""",
        """{ contentsByChapterIds(chapterIds: ["$chapter"]) { id } }""",
        """{ suggestionsByChapterIds(chapterIds: ["$chapter"], amount: 3) { type } }""",
        """{ mediaRecordsByIds(ids: ["$record"]) { downloadUrl } }""",
        """{ findMediaRecordsByIds(ids: ["$record"]) { downloadUrl } }""",
        """{ mediaRecordsByContentIds(contentIds: ["$media"]) { downloadUrl } }""",
        """{ mediaRecordsForCourses(courseIds: ["$course"]) { downloadUrl } }""",
        """{ forum(id: "$forum") { id } }""",
        """{ forumByCourseId(id: "$course") { id } }""",
        """{ thread(id: "$thread") { id } }""",
        """{ openQuestionByCourseId(id: "$course") { id } }""",
        """{ forumActivity(id: "$course") { courseId } }""",
        """{ submissionExerciseByUser(assessmentId: "$submission") { endDate } }""",
        """{ findQuizzesByAssessmentIds(assessmentIds: ["$quiz"]) { courseId } }""",
        """{ flashcardsByIds(itemIds: ["$card"]) { itemId } }""",
        """{ findFlashcardSetsByAssessmentIds(assessmentIds: ["$cards"]) { courseId } }""",
        """{ dueFlashcardsByCourseId(courseId: "$course") { itemId } }""",
        """{ findAssignmentsByAssessmentIds(assessmentIds: ["$assignment"]) { courseId } }""",
        """{ getUmlExerciseByAssessmentId(assessmentId: "$uml") { description } }""",
        """{ userCourseRewardScores(courseId: "$course") { power { value } } }""",
        """{ scoreboard(courseId: "$course") { userId } }""",
        """{ achievementsByCourseId(courseId: "$course") { name } }""",
        """{ getUser(userID: "${lecturer.id}") { name level } }""",
        """{ itemsByUserId(userId: "${lecturer.id}") { id } }""",
        """{ inventoriesForUsers(userIds: ["${lecturer.id}"]) { items { id } } }""",
        """{ equippedItems(userIds: ["${lecturer.id}"]) { tutorId } }""",
        """{ getWeeklyCourseLeaderboards(courseID: "$course", date: "2026-01-01") { id } }""",
        """{ getMonthlyCourseLeaderboards(courseID: "$course", date: "2026-01-01") { id } }""",
        """{ getAllTimeCourseLeaderboards(courseID: "$course", date: "2026-01-01") { id } }""",
        """{ tutorImmersiveWidgetSpeechContent(courseId: "$course") }""",
        """{ publicSettings(courseId: "$course") { key } }""",
        """{ tutorChats(courseId: "$course") { id } }""",
        """{ coursesByIds(ids: ["$course"]) { chapters { elements { id } } } }""",
        """{ coursesByIds(ids: ["$course"]) { suggestions(amount: 3) { type } } }""",
        """{ coursesByIds(ids: ["$course"]) { userProgress { progress } } }""",
        """{ coursesByIds(ids: ["$course"]) { skills { skillName } } }""",
        """{ coursesByIds(ids: ["$course"]) { mediaRecords { downloadUrl } } }""",
        """{ coursesByIds(ids: ["$course"]) { rewardScores { power { value } } } }""",
        """{ coursesByIds(ids: ["$course"]) { scoreboard { userId } } }""",
        """mutation { loginUser(courseId: "$course") }""",
        """mutation { logMediaRecordWorkedOn(mediaRecordId: "$record") { id } }""",
        """mutation { submitQuizAnswers(input: {quizId: "$quiz", answers: []}) { feedback { success } } }""",
        """mutation { logFlashcardLearned(input: {flashcardId: "$card", successful: true}) { success } }""",
        """mutation { uploadSolution(solution: {courseId: "$course", submissionExerciseId: "$submission"}) { id } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { createUmlSolution(studentId: "${outsider.id}", createFromPrevious: false) { id } } }""",
        """mutation { startProgrammingExercise(assessmentId: "$programming") { id } }""",
        """mutation { startIdeSession(repositoryId: "$repository") { url } }""",
        """mutation { createQuestionThread(thread: {forumId: "$forum", title: "T", question: {content: "C"}}) { id } }""",
        """mutation { createInfoThread(thread: {forumId: "$forum", title: "T", info: {content: "C"}}) { id } }""",
        """mutation { addPost(post: {threadId: "$thread", content: "C"}) { id } }""",
        """mutation { upvotePost(postId: "$post") { id } }""",
        """mutation { downvotePost(postId: "$post") { id } }""",
        """mutation { sendMessage(userInput: "What is a test?", courseId: "$course") { answer } }""",
        """mutation { generateHint(questionId: "$question") { hint } }""",
        """mutation { startTutorTurn(input: {courseId: "$course", question: "What is a test?"}) { id } }""",
    )

    /** What the lecturer has written: refused to every other student. Tutors moderate the forum. */
    private fun ofTheLecturerOrForTutors() = listOf(
        """mutation { updatePost(post: {id: "$post", content: "Mine"}) { id } }""",
        """mutation { deletePost(postId: "$post") { id } }""",
        """mutation { selectAnswer(postId: "$post") { id } }""",
        """mutation { addThreadToContent(threadContentReference: {threadId: "$thread", contentId: "$media"}) { threadId } }""",
        """mutation { deleteThread(threadId: "$thread") { id } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { evaluateLatestSolution(studentId: "${lecturer.id}") { id } } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { confirmEvaluation(solutionId: "$umlSolution", feedbackId: "${UUID.randomUUID()}") { id } } }""",
    )

    /** What belongs to somebody: refused to everybody else. */
    private fun ofTheLecturer() = listOf(
        """mutation { mutateUmlExercise(assessmentId: "$uml") { createUmlSolution(studentId: "${lecturer.id}", createFromPrevious: false) { id } } }""",
        """mutation { mutateUmlExercise(assessmentId: "$uml") { saveStudentSolution(studentId: "${lecturer.id}", diagram: {diagramCode: "x"}, submit: false) { id } } }""",
        """{ tutorChat(id: "$chat") { id } }""",
        """mutation { renameTutorChat(id: "$chat", title: "Theirs") { id } }""",
        """mutation { stopTutorTurn(turnId: "$turn") { id } }""",
        """mutation { deleteTutorChat(id: "$chat") }""",
        """mutation { updateSettings(userId: "${lecturer.id}", input: {gamification: ALL_GAMIFICATION_DISABLED}) { gamification } }""",
        """mutation { defaultSettings(userId: "${lecturer.id}") { gamification } }""",
        """mutation { markAllRead(userId: "${lecturer.id}") }""",
        """mutation { markOneRead(userId: "${lecturer.id}", notificationId: "$post") }""",
        """mutation { deleteAllNotifications(userId: "${lecturer.id}") }""",
        """mutation { deleteOneNotification(userId: "${lecturer.id}", notificationId: "$post") }""",
        """mutation { evaluatePlayerHexadScore(userId: "${lecturer.id}", input: {answers: []}) { defaultInput } }""",
        """{ notifications(userId: "${lecturer.id}") { id } }""",
        """{ countUnread(userId: "${lecturer.id}") }""",
        """{ findUserSettings(userId: "${lecturer.id}") { gamification } }""",
        """{ findUsersSettings(usersIds: ["${lecturer.id}"]) { gamification } }""",
        """{ getPlayerHexadScoreById(userId: "${lecturer.id}") { defaultInput } }""",
        """{ PlayerHexadScoreExists(userId: "${lecturer.id}") }""",
        """{ mediaRecordsForUsers(userIds: ["${lecturer.id}"]) { id } }""",
    )

    /** What belongs to the student: not even the lecturer may do it for them. */
    private fun ofTheStudent() = listOf(
        """mutation { createSolutionFile(name: "mine.pdf", solutionId: "$solution", assessmentId: "$submission", fileSize: 10) { id } }""",
        """mutation { confirmSubmissionFileUpload(fileId: "$solutionFile") { id } }""",
        """mutation { deleteSolutionFile(fileId: "$solutionFile", solutionId: "$solution") { id } }""",
    )

    /** For super users or course creators only. */
    private fun forTheInstallation() = listOf(
        """mutation { createCourse(input: {title: "Mine", description: "", startDate: "$PAST", endDate: "$SOON", published: true}) { id } }""",
        """mutation { createMediaRecord(input: {name: "mine.pdf", type: DOCUMENT, contentIds: []}) { id } }""",
        """mutation { updateSetting(key: "gamification.enabled", value: false) { value } }""",
        """mutation { resetSetting(key: "gamification.enabled") { value } }""",
        """mutation { deleteUser(userId: "${student.id}") { accountDeleted } }""",
        """mutation { itemReward(itemId: "${UUID.randomUUID()}") { unspentPoints } }""",
        """mutation { currencyReward(points: 1000) { unspentPoints } }""",
        """mutation { rebuildSearchIndex { queued } }""",
        """mutation { deleteMyAccount { accountDeleted } }""", // off unless an administrator allows it
        """{ findUserAccount(entry: "${student.id}") { id } }""",
        """{ adminSettings { key } }""",
        """{ mediaRecords { id } }""",
        """{ aiStatus { queued } }""",
        """{ aiProcessingProblems { name } }""",
    )

    /** Runs last, because in the end the lecturer deletes the course. */
    @Test
    @Order(Int.MAX_VALUE)
    fun `nobody gets what is not theirs`() {
        val before = lecturer.everything()
        SoftAssertions.assertSoftly { softly ->
            fun Client.isRefused(documents: List<String>) = documents.forEach { document ->
                val answer = send(document)
                softly.assertThat(isRefusal(document, answer)).describedAs("${person.userName}: $document -> $answer").isTrue()
            }
            student.isRefused(forLecturers() + groupedChanges() + ofTheLecturerOrForTutors() + ofTheLecturer() + forTheInstallation())
            outsider.isRefused(forLecturers() + groupedChanges() + forMembers() + ofTheLecturerOrForTutors() + ofTheLecturer() + ofTheStudent() + forTheInstallation())
            tutor.isRefused(forAdministrators() + groupedChanges() + ofTheLecturer() + ofTheStudent() + forTheInstallation())
            lecturer.isRefused(ofTheStudent() + forTheInstallation().drop(2))
        }
        app.settle()
        assertThat(lecturer.everything()).isEqualTo(before)

        // tutors grade, so they see who is in the course
        val members = tutor.run("""{ coursesByIds(ids: ["$course"]) { memberships { userId role } } }""")
        assertThat(members.list("/coursesByIds/0/memberships").map { it.uuid("/userId") }).contains(student.id, lecturer.id)

        // a solution shown in passing would be just as bad
        val hidden = """{ getUmlExerciseByAssessmentId(assessmentId: "$uml") { tutorSolution { diagramCode } }
            findAssignmentsByAssessmentIds(assessmentIds: ["$programming"]) { programmingExercise { setup { buildImage } } } }"""
        assertThat(student.send(hidden).toString()).doesNotContain("secret").contains("\"setup\":null")
        val search = """{ semanticSearch(queryText: "Quiz", courseWhitelist: ["$course"]) { score } }"""
        assertThat(isRefusal(search, outsider.send(search))).isTrue()

        // no token, a token of somebody else's realm, an expired one
        listOf(null, SignIn.token(student.person, issuer = "http://elsewhere/realms/meitrex"), SignIn.token(student.person, validFor = Duration.ofMinutes(-5)))
            .forEach { assertThat(student.post("{ currentUserInfo { id } }", emptyMap(), it).statusCode()).isEqualTo(401) }

        // the same documents work for those they are for, or fail for a reason other than access
        SoftAssertions.assertSoftly { softly ->
            fun Client.isAllowed(documents: List<String>) = documents.forEach { document ->
                val answer = send(document)
                softly.assertThat(answer.exception()).describedAs("${person.userName}: $document -> $answer").isNotIn(ACCESS_EXCEPTIONS + "InternalError")
            }
            student.isAllowed(forMembers().filter { "createUmlSolution" !in it && "startIdeSession" !in it })
            tutor.isAllowed(forTutors())
            lecturer.isAllowed(forLecturers())
        }
        app.settle()
    }

    @Test
    fun `nobody listens to the builds of others`() {
        val ownCourse = lecturer.createCourse("Builds") // the other test deletes its course
        student.join(ownCourse)
        val exercise = lecturer.run(
            """mutation(${'$'}assessment: CreateAssessmentInput!) { createProgrammingAssessment(assessmentInput: ${'$'}assessment,
                 input: {shortName: "sorting", languageTemplate: "java-gradle", totalCredits: 10}) { id } }""",
            "assessment" to assessment(lecturer.createChapter(ownCourse, 1), "Sorting", "ASSIGNMENT"),
        ).uuid("/createProgrammingAssessment/id")
        val started = lecturer.run("""mutation { startProgrammingExercise(assessmentId: "$exercise") { id repository { id } } }""")
        val ofExercise = """subscription { programmingExerciseBuildStatus(assessmentId: "$exercise") { state } }"""
        val ofParticipation = """subscription { programmingBuildStatus(participationId: "${started.uuid("/startProgrammingExercise/id")}") { state } }"""
        for (person in listOf(student, outsider)) {
            person.subscribe(ofExercise).use { assertThat(it.refusal()).isEqualTo("NoAccessToCourseException") }
            person.subscribe(ofParticipation).use { assertThat(it.refusal()).isEqualTo("MeitrexNotFoundException") }
        }
        lecturer.subscribe(ofExercise).use { all ->
            lecturer.subscribe(ofParticipation).use { one ->
                lecturer.run("""mutation { requestProgrammingBuild(repositoryId: "${started.uuid("/startProgrammingExercise/repository/id")}") { id } }""")
                assertThat(all.next().text("/programmingExerciseBuildStatus/state")).isEqualTo("QUEUED")
                assertThat(one.next().text("/programmingBuildStatus/state")).isEqualTo("QUEUED")
            }
        }
    }

    @Test
    fun `nobody listens to what is told to somebody else`() {
        val ownTurn = """subscription { tutorTurn(turnId: "$turn") { ... on TutorTurnSnapshot { turn { id } } } }"""
        val documents = listOf(
            """subscription { notificationAdded(userId: "${lecturer.id}") { title } }""",
            """subscription { proactiveFeedbackAdded(userId: "${lecturer.id}") { feedbackText } }""",
            ownTurn,
        )
        for (document in documents) {
            for (person in listOf(student, tutor, outsider)) {
                person.subscribe(document).use { assertThat(it.refusal()).describedAs("${person.person.userName}: $document").isIn(ACCESS_EXCEPTIONS) }
            }
            lecturer.subscribe(document).use { assertThat(it.isRefused).describedAs(document).isFalse() }
        }
        assertThat(schema.subscriptionType!!.fieldDefinitions.map { it.name }).describedAs("subscriptions tried here and above").containsExactlyInAnyOrder(
            "notificationAdded", "proactiveFeedbackAdded", "tutorTurn", "programmingBuildStatus", "programmingExerciseBuildStatus",
        )
    }

    @Test
    fun `every operation is listed above or is open to everybody`() {
        val documents = forLecturers() + groupedChanges() + forMembers() + ofTheLecturerOrForTutors() + ofTheLecturer() + ofTheStudent() + forTheInstallation()
        val tried = documents.map { Regex("""\{\s*(\w+)""").find(it)!!.groupValues[1] }.toSet()
        val triedOfUml = documents.mapNotNull { Regex("""$UML\([^)]*\) \{ (\w+)""").find(it)?.groupValues?.get(1) }
        assertThat(fieldsOf(groups().single { it.name == UML }).map { it.name } - triedOfUml).containsExactly("assessmentId")
        val all = listOfNotNull(schema.queryType, schema.mutationType).flatMap { type -> type.fieldDefinitions.map { it.name } }.toSet()
        assertThat(all - tried - ANYBODY).isEmpty()
        assertThat(ANYBODY - all).isEmpty()
    }

    /** What a lecturer sees of the course; nothing in it may change while others try their luck. */
    private fun Client.everything() = run(
        """{ coursesByIds(ids: ["$course"]) { title description published startDate endDate memberships { userId role }
               chapters { elements { title description number sections { name stages { id position requiredContents { id } } }
                 contents { id metadata { name tagNames rewardPoints } } } }
               mediaRecords { id name contentIds } }
             findQuizzesByAssessmentIds(assessmentIds: ["$quiz"]) { requiredCorrectAnswers questionPool { itemId } }
             findFlashcardSetsByAssessmentIds(assessmentIds: ["$cards"]) { flashcards { itemId } }
             submissionExerciseForLecturer(assessmentId: "$submission") { files { id } tasks { itemId } solutions { id files { id } result { status } } }
             findAssignmentsByAssessmentIds(assessmentIds: ["$assignment"]) { requiredPercentage totalCredits }
             getGradingsForAssignment(assessmentId: "$assignment") { studentId }
             thread(id: "$thread") { title posts { content upvotedByUsers downvotedByUsers } }
             adminSettings(courseId: "$course") { key value }
             findUserSettings(userId: "${lecturer.id}") { gamification } }""",
    )

    private fun JsonNode.exception(): String = at("/errors/0/extensions/exception").asString("")

    /** Any other error may mean that the document is wrong and proves nothing. */
    private fun isRefusal(document: String, answer: JsonNode) =
        answer.exception() in ACCESS_EXCEPTIONS + "FeatureDisabledException" ||
            !document.startsWith("mutation") && !answer.has("errors") && answer["data"].isEmptyThroughout()

    /** Some queries answer with null or an empty list instead of an error. */
    private fun JsonNode.isEmptyThroughout(): Boolean = isNull || (isContainer && values().all { it.isEmptyThroughout() })

    private companion object {
        const val UML = "mutateUmlExercise"
        val PAST = daysFromNow(-10)
        val SOON = daysFromNow(60)

        val ACCESS_EXCEPTIONS = setOf(
            "NoAccessToCourseException", "MissingGlobalPermissionsException", "NoAccessToMediaRecordException", "ForumPermissionException",
            "MeitrexNotFoundException",
        )

        /** Concerns only the current user, or is meant for everybody who has signed in. */
        val ANYBODY = setOf(
            "courses", "currentUserInfo", "currentUserWidgetSettings", "findPublicUserInfos",
            "inventoryForUser", "programmingLanguageTemplates", "userMediaRecords", "revokeGitCredentials",
            "forumActivityByUserId", "allProactiveFeedback", "latestProactiveFeedback",
            "joinCourse", "leaveCourse", "setNickname", "buyItem", "equipItem", "unequipItem",
            "lotteryRun", "sendRecommendationFeedback", "setCurrentUserWidgetSettings",
            // restricted to the accessible courses or the owner; tested in their modules
            "achievementsByUserId", "otherUserForumActivityByUserId", "threadsByContentId", "semanticSearch", "getSemanticallySimilarEntities",
            "proactiveFeedback", "programmingSubmission",
        )
    }
}
