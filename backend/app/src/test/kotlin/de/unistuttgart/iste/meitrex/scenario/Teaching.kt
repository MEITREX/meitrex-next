package de.unistuttgart.iste.meitrex.scenario

import java.time.OffsetDateTime
import java.util.UUID

/* What lecturers and students do most, as the user interface does it. */

val PDF = "%PDF-1.4\n1 0 obj<</Type/Catalog/Pages 2 0 R>>endobj 2 0 obj<</Type/Pages/Kids[]/Count 0>>endobj\ntrailer<</Root 1 0 R>>\n%%EOF".toByteArray()

fun daysFromNow(days: Long): String = OffsetDateTime.now().plusDays(days).toString()

/** Rich text as the editor stores it. */
fun slate(text: String) = listOf(mapOf("type" to "paragraph", "children" to listOf(mapOf("text" to text))))

private fun courseInput(title: String, published: Boolean) = mapOf(
    "title" to title, "description" to "About $title", "startDate" to daysFromNow(-10), "endDate" to daysFromNow(60), "published" to published,
)

fun Client.createCourse(title: String, published: Boolean = true): UUID =
    run("mutation(\$input: CreateCourseInput!) { createCourse(input: \$input) { id } }", "input" to courseInput(title, published)).uuid("/createCourse/id")

fun Client.publish(courseId: UUID, title: String) {
    run("mutation(\$input: UpdateCourseInput!) { updateCourse(input: \$input) { published } }", "input" to courseInput(title, true) + ("id" to courseId))
}

fun Client.join(courseId: UUID) {
    run("mutation(\$id: UUID!) { joinCourse(courseId: \$id) { role } }", "id" to courseId)
}

fun Client.createChapter(courseId: UUID, number: Int, title: String = "Chapter $number", startsInDays: Long = -9): UUID = run(
    "mutation(\$input: CreateChapterInput!) { createChapter(input: \$input) { id } }",
    "input" to mapOf(
        "courseId" to courseId, "title" to title, "description" to "", "number" to number,
        "startDate" to daysFromNow(startsInDays), "endDate" to daysFromNow(50),
    ),
).uuid("/createChapter/id")

fun Client.createSection(chapterId: UUID, name: String): UUID = run(
    "mutation(\$input: CreateSectionInput!) { createSection(input: \$input) { id } }", "input" to mapOf("chapterId" to chapterId, "name" to name),
).uuid("/createSection/id")

fun Client.createStage(sectionId: UUID, required: List<UUID>, optional: List<UUID> = emptyList()): UUID = run(
    "mutation(\$id: UUID!, \$input: CreateStageInput!) { mutateSection(sectionId: \$id) { createStage(input: \$input) { id } } }",
    "id" to sectionId, "input" to mapOf("requiredContents" to required, "optionalContents" to optional),
).uuid("/mutateSection/createStage/id")

fun metadata(chapterId: UUID, name: String, type: String, points: Int = 10) = mapOf(
    "name" to name, "type" to type, "suggestedDate" to daysFromNow(-1), "rewardPoints" to points, "chapterId" to chapterId, "tagNames" to listOf("test"),
)

fun assessment(chapterId: UUID, name: String, type: String, points: Int = 10) = mapOf(
    "metadata" to metadata(chapterId, name, type, points),
    "assessmentMetadata" to mapOf("skillPoints" to 5, "skillTypes" to listOf("UNDERSTAND"), "initialLearningInterval" to 7),
)

fun item(skill: String, vararg bloomLevels: String = arrayOf("UNDERSTAND")) = mapOf(
    "associatedSkills" to listOf(mapOf("skillName" to skill, "skillCategory" to "Software Engineering", "isCustomSkill" to true)),
    "associatedBloomLevels" to bloomLevels.toList(),
)

/** Each question has the answers "right" and "wrong". All have to be answered correctly. */
fun Client.createQuiz(chapterId: UUID, name: String, questions: Int, skill: String = "Testing", points: Int = 10): UUID {
    val quizId = run(
        "mutation(\$assessment: CreateAssessmentInput!, \$quiz: CreateQuizInput!) { createQuizAssessment(assessmentInput: \$assessment, quizInput: \$quiz) { id } }",
        "assessment" to assessment(chapterId, name, "QUIZ", points),
        "quiz" to mapOf("requiredCorrectAnswers" to questions, "questionPoolingMode" to "ORDERED"),
    ).uuid("/createQuizAssessment/id")
    repeat(questions) { addQuestion(quizId, "$name, question ${it + 1}", skill) }
    return quizId
}

const val ADD_QUESTION = """
    mutation(${'$'}id: UUID!, ${'$'}item: CreateItemInput!, ${'$'}question: CreateMultipleChoiceQuestionInputWithoutItem!) {
      mutateQuiz(assessmentId: ${'$'}id) {
        addMultipleChoiceQuestion(assessmentId: ${'$'}id, item: ${'$'}item, questionInput: ${'$'}question) { modifiedQuestion { itemId } }
      }
    }"""

fun question(text: String) = mapOf(
    "text" to slate(text),
    "answers" to listOf(
        mapOf("answerText" to slate("right"), "correct" to true, "feedback" to slate("Well done")),
        mapOf("answerText" to slate("wrong"), "correct" to false, "feedback" to slate("Read it again")),
    ),
)

fun Client.addQuestion(quizId: UUID, text: String, skill: String): UUID =
    run(ADD_QUESTION, "id" to quizId, "item" to item(skill), "question" to question(text)).uuid("/mutateQuiz/addMultipleChoiceQuestion/modifiedQuestion/itemId")

fun Client.createFlashcards(chapterId: UUID, name: String, cards: Int, skill: String = "Testing", points: Int = 10): UUID {
    val setId = run(
        """mutation(${'$'}assessment: CreateAssessmentInput!) {
             createFlashcardSetAssessment(assessmentInput: ${'$'}assessment, flashcardSetInput: {flashcards: []}) { id }
           }""",
        "assessment" to assessment(chapterId, name, "FLASHCARDS", points),
    ).uuid("/createFlashcardSetAssessment/id")
    repeat(cards) {
        run(
            """mutation(${'$'}id: UUID!, ${'$'}item: CreateItemInput!, ${'$'}card: CreateFlashcardInputWithoutItem!) {
                 mutateFlashcardSet(assessmentId: ${'$'}id) { createFlashcard(assessmentId: ${'$'}id, item: ${'$'}item, flashcardInput: ${'$'}card) { flashcard { itemId } } }
               }""",
            "id" to setId, "item" to item(skill, "REMEMBER"),
            "card" to mapOf(
                "sides" to listOf(
                    mapOf("label" to "Front", "text" to slate("Term ${it + 1}"), "isQuestion" to true, "isAnswer" to false),
                    mapOf("label" to "Back", "text" to slate("Meaning ${it + 1}"), "isQuestion" to false, "isAnswer" to true),
                ),
            ),
        )
    }
    return setId
}

/** Creates a record, uploads the file as a browser does, and reports the upload. */
fun Client.uploadPdf(name: String, content: ByteArray = PDF): UUID {
    val record = run(
        "mutation(\$input: CreateMediaRecordInput!) { createMediaRecord(input: \$input) { id } }",
        "input" to mapOf("name" to name, "type" to "DOCUMENT", "contentIds" to emptyList<UUID>()),
    ).uuid("/createMediaRecord/id")
    val url = run("mutation(\$id: UUID!, \$size: Float!) { createMediaRecordUpload(id: \$id, fileSize: \$size) }", "id" to record, "size" to content.size)
        .text("/createMediaRecordUpload")
    Storage.upload(url, content, "application/pdf")
    run("mutation(\$id: UUID!) { confirmMediaRecordUpload(id: \$id) { id } }", "id" to record)
    return record
}

/** Uploads a file of a submission exercise; [create] gets the variable `size` and returns its id and uploadUrl. */
fun Client.uploadFile(create: String, vararg variables: Pair<String, Any?>, content: ByteArray = PDF) {
    val file = run(create, *variables, "size" to content.size).first()
    Storage.upload(file.text("/uploadUrl"), content, "application/pdf")
    run("mutation(\$id: UUID!) { confirmSubmissionFileUpload(fileId: \$id) { uploaded } }", "id" to file.uuid("/id"))
}

fun Client.createMediaContent(chapterId: UUID, name: String, records: List<UUID>, points: Int = 10): UUID = run(
    """mutation(${'$'}content: CreateMediaContentInput!, ${'$'}records: [UUID!]!) {
         createMediaContentAndLinkRecords(contentInput: ${'$'}content, mediaRecordIds: ${'$'}records) { id }
       }""",
    "content" to mapOf("metadata" to metadata(chapterId, name, "MEDIA", points)), "records" to records,
).uuid("/createMediaContentAndLinkRecords/id")

// --- students ---

fun Client.workOnMedia(recordId: UUID) {
    run("mutation(\$id: UUID!) { logMediaRecordWorkedOn(mediaRecordId: \$id) { id } }", "id" to recordId)
}

/** Answers all questions the same way, "right" or "wrong", and returns whether the quiz was passed. */
fun Client.answerQuiz(quizId: UUID, answer: String = "right"): Boolean {
    val quiz = run(
        """query(${'$'}id: UUID!) {
             findQuizzesByAssessmentIds(assessmentIds: [${'$'}id]) { selectedQuestions { itemId ... on MultipleChoiceQuestion { answers { answerId answerText } } } }
           }""",
        "id" to quizId,
    )
    val answers = quiz.list("/findQuizzesByAssessmentIds/0/selectedQuestions").map { question ->
        val chosen = question.list("/answers").single { it.text("/answerText/0/children/0/text") == answer }
        mapOf("questionId" to question.uuid("/itemId"), "selectedAnswerIds" to listOf(chosen.uuid("/answerId")))
    }
    return run(
        "mutation(\$input: SubmitQuizAnswersInput!) { submitQuizAnswers(input: \$input) { feedback { success } } }",
        "input" to mapOf("quizId" to quizId, "answers" to answers),
    ).at("/submitQuizAnswers/feedback/success").asBoolean()
}

fun Client.cardsOf(setId: UUID): List<UUID> =
    run("query(\$id: UUID!) { findFlashcardSetsByAssessmentIds(assessmentIds: [\$id]) { flashcards { itemId } } }", "id" to setId)
        .list("/findFlashcardSetsByAssessmentIds/0/flashcards").map { it.uuid("/itemId") }

fun Client.learnFlashcards(setId: UUID) = cardsOf(setId).forEach {
    run(
        "mutation(\$input: LogFlashcardLearnedInput!) { logFlashcardLearned(input: \$input) { success } }",
        "input" to mapOf("flashcardId" to it, "successful" to true),
    )
}

fun Client.experience(): Int = run("query(\$id: ID!) { getUser(userID: \$id) { xpValue } }", "id" to id).at("/getUser/0/xpValue").asInt()

/** The page a student works from, as the frontend asks for it. */
val COURSE_PAGE = documentOf("student-course-page")

fun documentOf(name: String): String = checkNotNull(Client::class.java.getResource("/documents/$name.graphql")).readText()

fun Client.coursePage(courseId: UUID) = run(COURSE_PAGE, "id" to courseId)
