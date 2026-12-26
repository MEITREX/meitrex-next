package de.unistuttgart.iste.meitrex.scenario

import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.within
import org.junit.jupiter.api.Test
import tools.jackson.databind.JsonNode
import java.time.Duration
import java.time.LocalDate
import java.util.UUID

class LearningScenario {
    private val app = Meitrex.shared
    private val lecturer = app.signIn("lecturer", "course-creator")
    private val student = app.signIn("student")

    @Test
    fun `a lecturer prepares a course and a student works through it`() {
        // the lecturer prepares the course while nobody can see it
        val courseId = lecturer.createCourse("Software Quality", published = false)
        val chapterId = lecturer.createChapter(courseId, 1, "Testing basics")
        val sectionId = lecturer.createSection(chapterId, "Unit tests")
        val recordId = lecturer.uploadPdf("slides.pdf")
        val slides = lecturer.createMediaContent(chapterId, "Slides", listOf(recordId), points = 10)
        val quiz = lecturer.createQuiz(chapterId, "First quiz", questions = 2, points = 20)
        val cards = lecturer.createFlashcards(chapterId, "Terms", cards = 2, points = 30)
        lecturer.createStage(sectionId, required = listOf(slides, quiz))
        lecturer.createStage(sectionId, required = listOf(cards))
        lecturer.setting("gamification.quests.perDay", 10, courseId)
        assertThat(student.refusal(JOIN, "id" to courseId)).isEqualTo("MeitrexNotFoundException")

        // it is published, and the student joins and finds the first stage open
        lecturer.publish(courseId, "Software Quality")
        student.join(courseId)
        student.run("mutation(\$id: UUID!) { loginUser(courseId: \$id) }", "id" to courseId)
        var course = student.coursePage(courseId)
        assertThat(course.stages().map { it.at("/requiredContentsProgress").asDouble() }).containsExactly(0.0, 0.0)
        assertThat(student.stagesOpen(chapterId)).containsExactly(true, false)
        assertThat(course.list("/coursesByIds/0/suggestions").map { it.uuid("/content/id") }).contains(slides, quiz).doesNotContain(cards)
        assertThat(course.at("/coursesByIds/0/rewardScores/health/value").asInt()).isLessThan(100) // everything is overdue
        assertThat(course.quests().map { it.text("/description") })
            .anyMatch { "First quiz" in it }.anyMatch { "Slides" in it }.noneMatch { "Terms" in it }
        assertThat(course.quests()).noneMatch { it.at("/completed").asBoolean() }

        // the file is the one the lecturer uploaded, and only the lecturer can replace it
        val record = student.run("query(\$id: UUID!) { mediaRecordsByContentIds(contentIds: [\$id]) { id uploadUrl downloadUrl standardizedDownloadUrl contentType fileSize } }", "id" to slides)
            .at("/mediaRecordsByContentIds/0/0")
        assertThat(Storage.download(record.text("/downloadUrl"))).isEqualTo(PDF)
        assertThat(Storage.download(record.text("/standardizedDownloadUrl"))).isEqualTo(PDF)
        assertThat(record.text("/uploadUrl")).isEmpty()
        assertThat(record.text("/contentType")).isEqualTo("application/pdf")
        assertThat(record.at("/fileSize").asInt()).isEqualTo(PDF.size)

        // the student reads the slides and fails the quiz, whose solutions they cannot see
        student.workOnMedia(recordId)
        assertThat(student.solutionsShown(quiz)).isFalse()
        assertThat(lecturer.solutionsShown(quiz)).isTrue()
        assertThat(student.answerQuiz(quiz, "wrong")).isFalse()
        app.settle()
        assertThat(student.stagesOpen(chapterId)).containsExactly(true, false)
        assertThat(student.experience()).isEqualTo(MEDIA)
        val afterFailure = student.skill(courseId)

        // the second attempt opens the second stage
        assertThat(student.answerQuiz(quiz)).isTrue()
        app.settle()
        assertThat(student.stagesOpen(chapterId)).containsExactly(true, true)
        assertThat(student.experience()).isEqualTo(MEDIA + 2 * PER_ITEM + STAGE)
        assertThat(student.skill(courseId)).isGreaterThan(afterFailure)
        course = student.coursePage(courseId)
        assertThat(course.stages().map { it.at("/requiredContentsProgress").asDouble() }).containsExactly(100.0, 0.0)
        assertThat(course.at("/coursesByIds/0/rewardScores/growth/value").asInt()).isEqualTo(30)
        assertThat(course.quests().single { "First quiz" in it.text("/description") }.at("/completed").asBoolean()).isTrue()
        assertThat(course.quests().single { "Slides" in it.text("/description") }.at("/completed").asBoolean()).isTrue()

        // with the flashcards the student completes stage, chapter and course
        student.learnFlashcards(cards)
        app.settle()
        course = student.coursePage(courseId)
        assertThat(course.at("/coursesByIds/0/chapters/elements/0/userProgress/progress").asDouble()).isEqualTo(100.0)
        assertThat(course.stages().map { it.at("/requiredContentsProgress").asDouble() }).containsExactly(100.0, 100.0)
        val scores = course.at("/coursesByIds/0/rewardScores")
        assertThat(listOf("health", "fitness", "growth", "power").map { scores.at("/$it/value").asInt() }).containsExactly(100, 100, 60, 72)
        assertThat(scores.at("/growth/percentage").asDouble()).isEqualTo(1.0, within(1e-6))
        assertThat(course.at("/scoreboard/0/powerScore").asInt()).isEqualTo(72)
        assertThat(student.experience()).isEqualTo(MEDIA + 4 * PER_ITEM + 2 * STAGE + CHAPTER + COURSE + ACHIEVEMENT)
        assertThat(student.completedAchievements(courseId)).containsExactly("A First Start")
        assertThat(student.leaderboard(courseId)).containsExactly(student.id)

        // the lecturer sees the progress of the student, but not the other way round
        val progress = "query(\$content: UUID!, \$user: UUID!) { contentsByIds(ids: [\$content]) { progressDataForUser(userId: \$user) { isLearned log { success correctness } } } }"
        val log = lecturer.run(progress, "content" to quiz, "user" to student.id)
        assertThat(log.list("/contentsByIds/0/progressDataForUser/log").map { it.at("/correctness").asDouble() }).containsExactly(1.0, 0.0)
        student.refusal(progress, "content" to quiz, "user" to lecturer.id)
    }

    @Test
    fun `notifications arrive at once and stay until they are read`() {
        val courseId = lecturer.createCourse("Requirements")
        val chapterId = lecturer.createChapter(courseId, 1)
        val outsider = app.signIn("outsider")
        student.join(courseId)
        app.settle()
        val document = "subscription(\$id: UUID!) { notificationAdded(userId: \$id) { id title href read } }"
        student.subscribe(document, "id" to student.id).use { ofStudent ->
            outsider.subscribe(document, "id" to outsider.id).use { ofOutsider ->
                val quiz = lecturer.createQuiz(chapterId, "Elicitation", questions = 1)
                val live = ofStudent.next()["notificationAdded"]
                assertThat(live.text("/title")).isEqualTo("[Requirements] New quiz: Elicitation")
                assertThat(live.text("/href")).isEqualTo("/courses/$courseId/quiz/$quiz")

                app.settle()
                ofOutsider.assertSilent()
                val stored = student.notifications()
                assertThat(stored.list("/notifications").map { it.uuid("/id") }).containsExactly(live.uuid("/id"))
                assertThat(stored.at("/countUnread").asInt()).isEqualTo(1)
                student.run("mutation(\$id: UUID!) { markAllRead(userId: \$id) }", "id" to student.id)
                assertThat(student.notifications().at("/countUnread").asInt()).isZero()
            }
        }
        assertThat(outsider.refusal(NOTIFICATIONS, "id" to student.id)).isEqualTo("MissingGlobalPermissionsException")

        // who does not want to hear about lectures is left alone
        student.run("mutation(\$id: UUID!) { updateSettings(userId: \$id, input: {notification: {lecture: false}}) { gamification } }", "id" to student.id)
        lecturer.createQuiz(chapterId, "Prioritisation", questions = 1)
        app.settle()
        assertThat(student.notifications().list("/notifications")).hasSize(1)
    }

    @Test
    fun `answers, mentions and grades reach whom they concern, and only them`() {
        val courseId = lecturer.createCourse("Databases")
        val chapterId = lecturer.createChapter(courseId, 1)
        val classmate = app.signIn("classmate")
        listOf(student, classmate).forEach { it.join(courseId) }
        app.settle()
        val submission = lecturer.run(
            "mutation(\$assessment: CreateAssessmentInput!) { createSubmissionAssessment(assessmentInput: \$assessment, submissionExerciseInput: {endDate: \"${daysFromNow(7)}\"}) { id } }",
            "assessment" to assessment(chapterId, "Joins", "SUBMISSION"),
        ).uuid("/createSubmissionAssessment/id")
        app.settle()
        fun Client.bell(): List<String> {
            app.settle()
            return notifications().list("/notifications").map { it.text("/title") + " > " + it.text("/href").removePrefix("/courses/$courseId/") }
        }
        listOf(student, classmate, lecturer).forEach { it.run("mutation(\$id: UUID!) { deleteAllNotifications(userId: \$id) }", "id" to it.id) }

        val forum = student.run("query(\$id: UUID!) { forumByCourseId(id: \$id) { id } }", "id" to courseId).uuid("/forumByCourseId/id")
        val thread = student.run("""mutation { createQuestionThread(thread: {forumId: "$forum", title: "Why?", question: {content: "Why?"}}) { id } }""")
            .uuid("/createQuestionThread/id")
        fun Client.answer(text: String) = run(
            "mutation(\$post: InputPost!) { addPost(post: \$post) { id } }", "post" to mapOf("threadId" to thread, "content" to text),
        ).uuid("/addPost/id")
        val first = classmate.answer("Because.")
        assertThat(student.bell()).containsExactly("[Databases] New answer: Why? > forum/$thread#post-$first")
        lecturer.answer("No.")
        assertThat(student.bell()).containsExactly("[Databases] 2 new answers: Why? > forum/$thread#post-$first")
        val mention = """<span class="mention" data-type="mention" data-id="${classmate.id}">@x</span>"""
        val last = lecturer.answer("$mention is wrong")
        assertThat(classmate.bell()).containsExactly("[Databases] You were mentioned: Why? > forum/$thread#post-$last")
        assertThat(lecturer.bell()).isEmpty()

        // what is deleted disappears from the bell as well
        classmate.run("""mutation { deletePost(postId: "$first") { id } }""")
        assertThat(student.bell()).hasSize(1).noneMatch { "$first" in it }
        lecturer.run("""mutation { deleteThread(threadId: "$thread") { id } }""")
        assertThat(student.bell() + classmate.bell()).isEmpty()

        val solution = student.run("""mutation { uploadSolution(solution: {courseId: "$courseId", submissionExerciseId: "$submission"}) { id } }""").uuid("/uploadSolution/id")
        fun grade(status: String) =
            lecturer.run("""mutation { updateResult(result: {id: "$solution", assessmentId: "$submission", courseId: "$courseId", status: $status, results: []}) { id } }""")
        grade("passed")
        assertThat(student.bell()).containsExactly("[Databases] Graded: Joins > submissions/$submission")
        grade("pending")
        assertThat(student.bell() + classmate.bell()).isEmpty()
        student.run("mutation(\$id: UUID!) { updateSettings(userId: \$id, input: {notification: {grade: false}}) { gamification } }", "id" to student.id)
        grade("passed")
        assertThat(student.bell()).isEmpty()
    }

    @Test
    fun `a WebSocket does not outlive the token it was opened with`() {
        val token = SignIn.token(student.person, validFor = Duration.ofSeconds(2))
        Subscription(app.port, token, "subscription(\$id: UUID!) { notificationAdded(userId: \$id) { id } }", mapOf("id" to student.id)).use {
            assertThat(it.closed()).isEqualTo(4403)
        }
    }

    @Test
    fun `students cannot work ahead of the chapters`() {
        val courseId = lecturer.createCourse("Planned ahead")
        val chapterId = lecturer.createChapter(courseId, 1, startsInDays = 7)
        val recordId = lecturer.uploadPdf("ahead.pdf")
        lecturer.createMediaContent(chapterId, "Slides", listOf(recordId))
        val quiz = lecturer.createQuiz(chapterId, "Quiz", questions = 1)
        val card = lecturer.cardsOf(lecturer.createFlashcards(chapterId, "Cards", cards = 1)).single()
        student.join(courseId)

        listOf(
            "mutation(\$id: UUID!) { submitQuizAnswers(input: {quizId: \$id, answers: []}) { feedback { success } } }" to quiz,
            "mutation(\$id: UUID!) { logFlashcardLearned(input: {flashcardId: \$id, successful: true}) { success } }" to card,
            "mutation(\$id: UUID!) { logMediaRecordWorkedOn(mediaRecordId: \$id) { id } }" to recordId,
        ).forEach { (document, id) -> assertThat(student.refusal(document, "id" to id)).describedAs(document).isNotIn("", "InternalError") }
        app.settle()
        val progress = student.run("query(\$id: UUID!) { contentsByCourseIds(courseIds: [\$id]) { userProgressData { isLearned log { success } } } }", "id" to courseId)
        assertThat(progress.list("/contentsByCourseIds/0").flatMap { it.list("/userProgressData/log") }).isEmpty()
        assertThat(lecturer.answerQuiz(quiz)).isTrue()
    }

    private fun Client.notifications() = run(NOTIFICATIONS, "id" to id)

    private fun Client.stagesOpen(chapterId: UUID) = run(
        "query(\$id: UUID!) { contentsByChapterIds(chapterIds: [\$id]) { metadata { chapter { sections { stages { isAvailableToBeWorkedOn } } } } } }", "id" to chapterId,
    ).list("/contentsByChapterIds/0/0/metadata/chapter/sections/0/stages").map { it.at("/isAvailableToBeWorkedOn").asBoolean() }

    private fun Client.solutionsShown(quizId: UUID) = run(
        """query(${'$'}id: UUID!) {
             findQuizzesByAssessmentIds(assessmentIds: [${'$'}id]) { selectedQuestions { ... on MultipleChoiceQuestion { answers { correct } } } }
           }""",
        "id" to quizId,
    ).list("/findQuizzesByAssessmentIds/0/selectedQuestions").flatMap { it.list("/answers") }.also { assertThat(it).isNotEmpty() }.any { it.at("/correct").asBoolean() }

    private fun Client.skill(courseId: UUID) =
        run("query(\$id: UUID!) { coursesByIds(ids: [\$id]) { skills { skillName skillLevels { understand { value } } } } }", "id" to courseId)
            .list("/coursesByIds/0/skills").single { it.text("/skillName") == "Testing" }.at("/skillLevels/understand/value").asDouble()

    private fun Client.completedAchievements(courseId: UUID) =
        run("query(\$id: UUID!) { achievementsByCourseId(courseId: \$id) { name completed } }", "id" to courseId)
            .list("/achievementsByCourseId").filter { it.at("/completed").asBoolean() }.map { it.text("/name") }

    private fun Client.leaderboard(courseId: UUID) = run(
        "query(\$id: ID!, \$date: String!) { getAllTimeCourseLeaderboards(courseID: \$id, date: \$date) { userScores { score user { refUserID } } } }",
        "id" to courseId, "date" to LocalDate.now().toString(),
    ).list("/getAllTimeCourseLeaderboards").flatMap { it.list("/userScores") }.map { it.uuid("/user/refUserID") }

    private companion object {
        const val JOIN = "mutation(\$id: UUID!) { joinCourse(courseId: \$id) { role } }"
        const val NOTIFICATIONS = "query(\$id: UUID!) { notifications(userId: \$id) { id title href } countUnread(userId: \$id) }"

        // experience points as they are by default
        const val MEDIA = 2
        const val PER_ITEM = 2
        const val STAGE = 20
        const val CHAPTER = 200
        const val COURSE = 500
        const val ACHIEVEMENT = 30
    }
}

internal fun JsonNode.stages() = list("/coursesByIds/0/chapters/elements/0/sections/0/stages")
internal fun JsonNode.quests() = list("/coursesByIds/0/dailyQuests/quests")

internal fun Client.setting(key: String, value: Any, courseId: UUID?) {
    run("mutation(\$key: String!, \$value: JSON!, \$id: UUID) { updateSetting(key: \$key, value: \$value, courseId: \$id) { value } }", "key" to key, "value" to value, "id" to courseId)
}
