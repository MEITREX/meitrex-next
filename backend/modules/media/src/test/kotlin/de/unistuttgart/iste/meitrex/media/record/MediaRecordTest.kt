package de.unistuttgart.iste.meitrex.media.record

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentContentMutatedEvent
import de.unistuttgart.iste.meitrex.contracts.event.AssessmentType
import de.unistuttgart.iste.meitrex.contracts.event.ContentChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentMediaRecordLinksSetEvent
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordDeletedEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordInfoEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaRecordWorkedOnEvent
import de.unistuttgart.iste.meitrex.contracts.event.MediaType
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.media.MediaApi
import de.unistuttgart.iste.meitrex.generated.dto.ContentMetadata
import de.unistuttgart.iste.meitrex.generated.dto.ContentType
import de.unistuttgart.iste.meitrex.generated.dto.DocumentRecordSegment
import de.unistuttgart.iste.meitrex.generated.dto.MediaContent
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordSegment
import de.unistuttgart.iste.meitrex.generated.dto.MediaRecordSegmentSemanticSearchResult
import de.unistuttgart.iste.meitrex.generated.dto.SemanticSearchResult
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.generated.dto.VideoRecordSegment
import de.unistuttgart.iste.meitrex.media.MediaTest
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.testing.membership
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.testUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.stereotype.Controller
import java.time.OffsetDateTime
import java.util.UUID

/** Stands in for the search of the ai module, to which segments belong. */
@Controller
class SegmentSearch {
    var found: List<MediaRecordSegment> = emptyList()

    @QueryMapping
    fun semanticSearch(): List<SemanticSearchResult> = found.map { MediaRecordSegmentSemanticSearchResult(score = 1.0, mediaRecordSegment = it) }
}

class MediaRecordTest(
    @Autowired val mediaApi: MediaApi,
    @Autowired val publisher: DomainEvents,
    @Autowired val segments: SegmentSearch,
    @Autowired val notices: MaterialNotices,
) : MediaTest() {
    private val course = UUID.randomUUID()
    private val lecturer = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
    private val student = userInCourse(course)
    private val outsider = userInCourse(UUID.randomUUID(), UserRoleInCourse.ADMINISTRATOR)

    private fun create(user: LoggedInUser = lecturer, contentIds: List<UUID> = emptyList(), type: String = "DOCUMENT", name: String = "Slides.pdf"): UUID =
        user.run(
            "mutation(\$input: CreateMediaRecordInput!) { createMediaRecord(input: \$input) { id } }",
            "input" to mapOf("name" to name, "type" to type, "contentIds" to contentIds.map { it.toString() }),
        ).id("createMediaRecord.id")

    private fun addToCourse(courseId: UUID, vararg records: UUID) = """
        mutation { setMediaRecordsForCourse(courseId: "$courseId", mediaRecordIds: [${records.joinToString { "\"$it\"" }}]) { id courseIds } }"""

    private fun link(content: UUID, vararg records: UUID) = """
        mutation { setLinkedMediaRecordsForContent(contentId: "$content", mediaRecordIds: [${records.joinToString { "\"$it\"" }}]) { id } }"""

    private fun byId(id: UUID, fields: String = "id") = """{ mediaRecordsByIds(ids: ["$id"]) { $fields } }"""

    @Test
    fun `only people who teach may create records`() {
        val mutation = """mutation { createMediaRecord(input: {name: "x", type: VIDEO, contentIds: []}) { id } }"""
        assertThat(student.errorOf(mutation)).isEqualTo("NO_ACCESS")
        testUser(realmRoles = setOf(LoggedInUser.RealmRole.COURSE_CREATOR)).run(mutation).id("createMediaRecord.id")
        lecturer.run(mutation).id("createMediaRecord.id")
    }

    @Test
    fun `characters that nobody sees are taken out of names`() {
        val record = create(name = "a\u0000\u202Eb.pdf")
        assertThat(lecturer.run(byId(record, "name")).text("mediaRecordsByIds[0].name")).isEqualTo("ab.pdf")
    }

    @Test
    fun `a record is private until it is in a course`() {
        val record = create()
        lecturer.run(byId(record)).id("mediaRecordsByIds[0].id")
        assertThat(student.errorOf(byId(record))).isEqualTo("NoAccessToMediaRecordException")
        assertThat(student.run("""{ findMediaRecordsByIds(ids: ["$record", "${UUID.randomUUID()}"]) { id } }""").texts("findMediaRecordsByIds"))
            .containsExactly(null, null)

        lecturer.run(addToCourse(course, record)).ids("setMediaRecordsForCourse[0].courseIds").let { assertThat(it).containsExactly(course) }
        assertThat(student.run(byId(record)).id("mediaRecordsByIds[0].id")).isEqualTo(record)
        assertThat(outsider.errorOf(byId(record))).isEqualTo("NoAccessToMediaRecordException")
        assertThat(outsider.errorOf("""{ mediaRecordsForCourses(courseIds: ["$course"]) { id } }""")).isEqualTo("NO_ACCESS")
    }

    @Test
    fun `nobody gets internal addresses, and only who may replace the file one for uploads`() {
        val record = create(contentIds = listOf(contentIn(course)))
        val fields = "uploadUrl downloadUrl internalUploadUrl internalDownloadUrl"
        for (user in listOf(student, lecturer)) {
            val shown = user.run(byId(record, fields))
            for (field in fields.split(' ')) assertThat(shown.text("mediaRecordsByIds[0].$field")).describedAs(field).isEmpty()
        }
        val uploadUrl = lecturer.uploadUrl(record)
        assertThat(uploadUrl).startsWith("public:put/media/uploads/$record/")
        for (user in listOf(student, userInCourse(course, UserRoleInCourse.TUTOR), outsider)) {
            assertThat(user.errorOf(createUpload(record))).isEqualTo("NoAccessToMediaRecordException")
        }
        storage.upload(uploadUrl)
        lecturer.run("""mutation { confirmMediaRecordUpload(id: "$record") { id } }""").id("confirmMediaRecordUpload.id")
        assertThat(student.run(byId(record, fields)).text("mediaRecordsByIds[0].downloadUrl")).startsWith("public:get/media/$record/")
    }

    @Test
    fun `one cannot pull a record of somebody else into one's own course`() {
        val record = create()
        lecturer.run(addToCourse(course, record))
        val otherCourse = outsider.courseMemberships.single().courseId
        assertThat(outsider.errorOf(addToCourse(otherCourse, record))).isEqualTo("NoAccessToMediaRecordException")
        assertThat(outsider.errorOf(link(contentIn(otherCourse), record))).isEqualTo("NoAccessToMediaRecordException")
        assertThat(student.errorOf(addToCourse(course, record))).isEqualTo("NO_ACCESS")
        assertThat(student.errorOf("""mutation { deleteMediaRecord(id: "$record") }""")).isEqualTo("NoAccessToMediaRecordException")
        assertThat(outsider.errorOf("""mutation { deleteMediaRecord(id: "$record") }""")).isEqualTo("NoAccessToMediaRecordException")
    }

    @Test
    fun `only administrators of all courses of a record change it, the others take it out of their course`() {
        val secondCourse = UUID.randomUUID()
        val both = testUser(lecturer.id, membership(course, UserRoleInCourse.ADMINISTRATOR), membership(secondCourse, UserRoleInCourse.ADMINISTRATOR))
        val (ofFirst, ofSecond) = contentIn(course) to contentIn(secondCourse)
        val record = create(both, contentIds = listOf(ofFirst, ofSecond))
        upload(record, by = both)
        val second = userInCourse(secondCourse, UserRoleInCourse.ADMINISTRATOR)
        val update = """mutation { updateMediaRecord(input: {id: "$record", name: "New", type: VIDEO, contentIds: ["$ofFirst", "$ofSecond"]}) { name courseIds } }"""
        val confirm = """mutation { confirmMediaRecordUpload(id: "$record") { id } }"""
        val delete = """mutation { deleteMediaRecord(id: "$record") }"""
        // the creator, once she no longer teaches the other course, is no exception
        for (user in listOf(second, lecturer)) for (change in listOf(update, createUpload(record), confirm, delete)) {
            assertThat(user.errorOf(change)).describedAs(change).isEqualTo("USED_IN_OTHER_COURSE")
        }
        assertThat(both.run(update).ids("updateMediaRecord.courseIds")).containsExactlyInAnyOrder(course, secondCourse)

        val remove = """mutation { removeMediaRecordsFromCourse(courseId: "$secondCourse", mediaRecordIds: ["$record"]) }"""
        for (user in listOf(lecturer, userInCourse(secondCourse))) assertThat(user.errorOf(remove)).isEqualTo("NO_ACCESS")
        events.all.clear()
        assertThat(second.run(remove).ids("removeMediaRecordsFromCourse")).containsExactly(record)
        assertThat(events.of<ContentMediaRecordLinksSetEvent>()).containsExactly(ContentMediaRecordLinksSetEvent(ofSecond, emptyList()))
        assertThat(second.errorOf(byId(record))).isEqualTo("NoAccessToMediaRecordException")
        assertThat(student.run(byId(record, "downloadUrl")).text("mediaRecordsByIds[0].downloadUrl")).isNotEmpty()
        lecturer.run(delete).id("deleteMediaRecord")
    }

    @Test
    fun `linking replaces the records of the content and brings them into its course`() {
        val content = contentIn(course)
        val (first, second) = List(2) { create() }
        lecturer.run(link(content, first)).id("setLinkedMediaRecordsForContent[0].id")
        lecturer.run(link(content, second)).id("setLinkedMediaRecordsForContent[0].id")
        assertThat(student.run("""{ mediaRecordsByContentIds(contentIds: ["$content"]) { id courseIds } }""").ids("mediaRecordsByContentIds[0][*].id"))
            .containsExactly(second)
        assertThat(events.of<ContentMediaRecordLinksSetEvent>().map { it.mediaRecordIds }).containsExactly(listOf(first), listOf(second))
        assertThat(mediaApi.mediaRecordIdsByContentIds(listOf(content))).isEqualTo(mapOf(content to listOf(second)))
        assertThat(mediaApi.contentIdsByMediaRecordIds(listOf(first, second))).isEqualTo(mapOf(first to emptyList(), second to listOf(content)))
        assertThat(student.errorOf(link(content, first))).isEqualTo("NO_ACCESS")
        assertThat(lecturer.errorOf(link(content, UUID.randomUUID()))).isEqualTo("NOT_FOUND")
    }

    @Test
    fun `contents given when creating or updating are links too`() {
        val (first, second) = List(2) { contentIn(course) }
        val record = create(contentIds = listOf(first))
        lecturer.run("""mutation { updateMediaRecord(input: {id: "$record", name: "x", type: DOCUMENT, contentIds: ["$second"]}) { contentIds } }""")
            .ids("updateMediaRecord.contentIds").let { assertThat(it).containsExactly(second) }
        assertThat(events.of<ContentMediaRecordLinksSetEvent>()).containsExactlyInAnyOrder(
            ContentMediaRecordLinksSetEvent(first, listOf(record)),
            ContentMediaRecordLinksSetEvent(first, emptyList()),
            ContentMediaRecordLinksSetEvent(second, listOf(record)),
        )
        val elsewhere = contentIn(UUID.randomUUID())
        assertThat(lecturer.errorOf("""mutation { createMediaRecord(input: {name: "x", type: VIDEO, contentIds: ["$elsewhere"]}) { id } }"""))
            .isEqualTo("NO_ACCESS")
    }

    @Test
    fun `creates a media content together with its links`() {
        val record = create()
        val chapter = UUID.randomUUID()
        val content = contentIn(course)
        every { courses.courseIdOfChapter(chapter) } returns course
        every { contents.createMediaContent(course, any()) } returns MediaContent(
            id = content, metadata = mockk<ContentMetadata>(), userProgressData = mockk(), progressDataForUser = mockk(),
            isAvailableToBeWorkedOn = true, required = true,
        )
        val mutation = """mutation { createMediaContentAndLinkRecords(mediaRecordIds: ["$record"], contentInput: {metadata:
            {name: "x", type: ${ContentType.MEDIA}, suggestedDate: "2026-01-01T00:00:00Z", rewardPoints: 1, chapterId: "$chapter"}}) { id mediaRecords { id } } }"""
        assertThat(student.errorOf(mutation)).isEqualTo("NO_ACCESS")
        assertThat(lecturer.run(mutation).ids("createMediaContentAndLinkRecords.mediaRecords[*].id")).containsExactly(record)
    }

    @Test
    fun `a content is finished once all its records have been worked on`() {
        val content = contentIn(course)
        val (first, second) = List(2) { create(contentIds = listOf(content)) }
        fun log(id: UUID) = student.run("""mutation { logMediaRecordWorkedOn(mediaRecordId: "$id") { userProgressData { workedOn dateWorkedOn } } }""")
        assertThat(student.run(byId(first, "userProgressData { workedOn }")).text("mediaRecordsByIds[0].userProgressData.workedOn")).isEqualTo("false")

        assertThat(log(first).text("logMediaRecordWorkedOn.userProgressData.workedOn")).isEqualTo("true")
        assertThat(events.of<ContentProgressedEvent>()).isEmpty()
        log(second).text("logMediaRecordWorkedOn.userProgressData.dateWorkedOn")
        log(second)
        val finished = events.of<ContentProgressedEvent>().single()
        assertThat(listOf(finished.userId, finished.contentId, finished.success, finished.correctness)).containsExactly(student.id, content, true, 1.0)
        assertThat(events.of<MediaRecordWorkedOnEvent>().map { it.wasAlreadyWorkedOn }).containsExactly(false, false, true)
        assertThat(outsider.errorOf("""mutation { logMediaRecordWorkedOn(mediaRecordId: "$first") { id } }""")).isEqualTo("NoAccessToMediaRecordException")
    }

    @Test
    fun `a content linked or opened after its record was watched can still be finished, once`() {
        val (early, late, closed) = List(3) { contentIn(course) }
        val record = create(contentIds = listOf(early, closed))
        locked += closed
        fun log() = student.run("""mutation { logMediaRecordWorkedOn(mediaRecordId: "$record") { id } }""").id("logMediaRecordWorkedOn.id")
        fun finished() = events.of<ContentProgressedEvent>().map { it.contentId }
        log()
        assertThat(finished()).containsExactly(early)
        lecturer.run(link(late, record)).ids("setLinkedMediaRecordsForContent[*].id")
        log()
        assertThat(finished()).containsExactly(early, late)
        locked.clear()
        repeat(2) { log() }
        assertThat(finished()).containsExactly(early, late, closed)
    }

    private fun upload(record: UUID, contentType: String = "application/pdf", by: LoggedInUser = lecturer) {
        storage.upload(by.uploadUrl(record), contentType = contentType)
        by.run("""mutation { confirmMediaRecordUpload(id: "$record") { id } }""").id("confirmMediaRecordUpload.id")
    }

    @Test
    fun `students open a file once one of its contents is available`() {
        val (first, second) = List(2) { contentIn(course) }
        val record = create(contentIds = listOf(first, second))
        val ofCourse = create().also { lecturer.run(addToCourse(course, it)) }
        listOf(record, ofCourse).forEach { upload(it) }
        locked += listOf(first, second)
        val fields = "id downloadUrl attachmentUrl standardizedDownloadUrl"
        fun LoggedInUser.address() = run(byId(record, fields)).text("mediaRecordsByIds[0].downloadUrl")

        val shown = student.run("""{ mediaRecordsByContentIds(contentIds: ["$first"]) { $fields } }""")
        assertThat(shown.id("mediaRecordsByContentIds[0][0].id")).isEqualTo(record)
        assertThat(shown.text("mediaRecordsByContentIds[0][0].downloadUrl")).isEmpty()
        shown.path("mediaRecordsByContentIds[0][0].standardizedDownloadUrl").valueIsNull().path("mediaRecordsByContentIds[0][0].attachmentUrl").valueIsNull()
        val log = """mutation { logMediaRecordWorkedOn(mediaRecordId: "$record") { id } }"""
        assertThat(student.errorOf(log)).isEqualTo("NOT_AVAILABLE")
        for (staff in listOf(lecturer, userInCourse(course, UserRoleInCourse.TUTOR), superUser())) assertThat(staff.address()).isNotEmpty()
        locked -= second
        assertThat(student.address()).isNotEmpty()
        assertThat(student.run(byId(record, fields)).text("mediaRecordsByIds[0].attachmentUrl")).isEqualTo(student.address().replace("get", "save"))
        student.run(log).id("logMediaRecordWorkedOn.id")
        // still being prepared, or taken out of its content again
        student.run(byId(ofCourse, fields)).path("mediaRecordsByIds[0].downloadUrl").entity(String::class.java).isEqualTo("")
            .path("mediaRecordsByIds[0].standardizedDownloadUrl").valueIsNull().path("mediaRecordsByIds[0].attachmentUrl").valueIsNull()
        lecturer.run(link(second)).path("setLinkedMediaRecordsForContent").hasValue()
        assertThat(student.address()).isEmpty()
    }

    @Test
    fun `students find in the list of a course only what they can open`() {
        val (open, closed) = List(2) { contentIn(course) }
        val shown = create(contentIds = listOf(open))
        val hidden = create(contentIds = listOf(closed), name = "Solution.pdf")
        val prepared = create().also { lecturer.run(addToCourse(course, it)) }
        val picture = create().also { lecturer.run(addToCourse(course, it)) }
        mutated(open, picture)
        locked += closed
        val list = """{ mediaRecordsForCourses(courseIds: ["$course"]) { id } }"""
        assertThat(student.run(list).ids("mediaRecordsForCourses[0][*].id")).containsExactly(shown)
        for (staff in listOf(lecturer, userInCourse(course, UserRoleInCourse.TUTOR))) {
            assertThat(staff.run(list).ids("mediaRecordsForCourses[0][*].id")).containsExactly(shown, hidden, prepared, picture)
        }
        // search and tutor follow the same rule
        val all = listOf(shown, hidden, prepared, picture)
        assertThat(mediaApi.recordIdsOpenTo(student, all)).containsExactly(shown)
        assertThat(mediaApi.recordIdsOpenTo(lecturer, all)).containsExactlyInAnyOrderElementsOf(all)
        assertThat(mediaApi.recordIdsOpenTo(outsider, all)).isEmpty()
    }

    private fun mutated(assessment: UUID, vararg records: UUID, at: OffsetDateTime = OffsetDateTime.now(), courseId: UUID = course) {
        publisher.publish(AssessmentContentMutatedEvent(courseId, assessment, AssessmentType.QUIZ, emptyList(), records.toSet(), at))
        allEventsHandled()
    }

    @Test
    fun `a picture in a question is open with its quiz`() {
        val quiz = contentIn(course)
        val picture = create().also { lecturer.run(addToCourse(course, it)) }
        upload(picture, "image/png")
        fun LoggedInUser.address() = run(byId(picture, "downloadUrl")).text("mediaRecordsByIds[0].downloadUrl")
        assertThat(student.address()).isEmpty()
        val before = OffsetDateTime.now().minusMinutes(1)
        mutated(quiz, picture)
        assertThat(student.address()).isNotEmpty()
        // it is part of a question and not material, so it brings no points
        assertThat(student.errorOf("""mutation { logMediaRecordWorkedOn(mediaRecordId: "$picture") { id } }""")).isEqualTo("NOT_AVAILABLE")
        assertThat(events.of<MediaRecordWorkedOnEvent>()).isEmpty()
        locked += quiz
        assertThat(student.address()).isEmpty()
        locked -= quiz
        mutated(quiz, at = before) // arrives late
        assertThat(student.address()).isNotEmpty()
        mutated(quiz)
        assertThat(student.address()).isEmpty()
        mutated(quiz, picture)
        publisher.publish(ContentChangeEvent(listOf(quiz), CrudOperation.DELETE))
        eventually { assertThat(student.address()).isEmpty() }
    }

    @Test
    fun `embedding the file of another course does not open it`() {
        val picture = create().also { lecturer.run(addToCourse(course, it)) }
        upload(picture, "image/png")
        val elsewhere = outsider.courseMemberships.single().courseId
        mutated(contentIn(elsewhere), picture, courseId = elsewhere)
        val inBoth = testUser(UUID.randomUUID(), membership(course, UserRoleInCourse.STUDENT), membership(elsewhere, UserRoleInCourse.STUDENT))
        assertThat(inBoth.run(byId(picture, "downloadUrl")).text("mediaRecordsByIds[0].downloadUrl")).isEmpty()
        assertThat(outsider.errorOf(byId(picture))).isEqualTo("NoAccessToMediaRecordException")
    }

    @Test
    fun `only plain media are shown in the browser`() {
        val record = create()
        val shown = listOf("application/pdf", "image/png", "video/mp4", "audio/mpeg")
        val saved = listOf("text/html", "image/svg+xml", "application/xhtml+xml", "text/html;charset=utf-8", "nonsense")
        for (type in shown + saved) {
            upload(record, type)
            assertThat(lecturer.run(byId(record, "downloadUrl")).text("mediaRecordsByIds[0].downloadUrl")).describedAs(type)
                .startsWith(if (type in shown) "public:get/" else "public:save/")
        }
    }

    @Test
    fun `segments of documents and videos lead to their records`() {
        val (document, video) = listOf(create(name = "Slides.pdf"), create(type = "VIDEO", name = "Lecture 1"))
        lecturer.run(addToCourse(course, document, video))
        segments.found = listOf(
            DocumentRecordSegment(id = UUID.randomUUID(), mediaRecordId = document, page = 1, text = "", thumbnail = ""),
            VideoRecordSegment(id = UUID.randomUUID(), mediaRecordId = video, startTime = 5, screenText = "", transcript = "", thumbnail = ""),
            DocumentRecordSegment(id = UUID.randomUUID(), mediaRecordId = document, page = 2, text = "", thumbnail = ""),
        )
        val found = student.run(
            """{ semanticSearch(queryText: "x") { ... on MediaRecordSegmentSemanticSearchResult { mediaRecordSegment {
                ... on DocumentRecordSegment { mediaRecord { name } } ... on VideoRecordSegment { mediaRecord { name } } } } } }""",
        )
        assertThat(found.texts("semanticSearch[*].mediaRecordSegment.mediaRecord.name")).containsExactly("Slides.pdf", "Lecture 1", "Slides.pdf")
    }

    @Test
    fun `deleting removes the files`() {
        val record = create()
        storage.upload(lecturer.uploadUrl(record))
        lecturer.run("""mutation { confirmMediaRecordUpload(id: "$record") { id } }""").id("confirmMediaRecordUpload.id")
        storage.upload(lecturer.uploadUrl(record), etag = "v2") // not confirmed
        assertThat(stored()).hasSize(2)
        lecturer.run("""mutation { deleteMediaRecord(id: "$record") }""").id("deleteMediaRecord")
        assertThat(stored()).isEmpty()
        assertThat(events.of<MediaRecordDeletedEvent>()).containsExactly(MediaRecordDeletedEvent(record))
    }

    @Test
    fun `deleted contents and courses are forgotten`() {
        val content = contentIn(course)
        val record = create(contentIds = listOf(content))
        repeat(2) { publisher.publish(ContentChangeEvent(listOf(content), CrudOperation.DELETE)) }
        publisher.publish(CourseChangeEvent(course, CrudOperation.DELETE))
        eventually { assertThat(listOf(count("media_record_content"), count("media_record_course"))).containsOnly(0) }
        allEventsHandled()
        assertThat(mediaApi.mediaRecordsByIds(listOf(record, UUID.randomUUID()))).hasSize(1)
    }

    @Test
    fun `shows page count and duration from processing`() {
        val record = create()
        publisher.publish(MediaRecordInfoEvent(record, MediaType.DOCUMENT, null, 42))
        eventually { assertThat(lecturer.run(byId(record, "pageCount")).text("mediaRecordsByIds[0].pageCount")).isEqualTo("42") }
    }

    private val now = OffsetDateTime.now()

    /** The course and its only chapter start and end now and then; the student and the lecturer are its members. */
    private fun courseIs(published: Boolean = true, start: OffsetDateTime = now.minusDays(1), chapterStart: OffsetDateTime = start) {
        every { courses.courseById(course) } returns mockk {
            every { id } returns course
            every { this@mockk.published } returns published
            every { startDate } returns start
            every { endDate } returns now.plusDays(100)
        }
        every { courses.chaptersByIds(any()) } answers {
            firstArg<List<UUID>>().map { chapter -> mockk { every { id } returns chapter; every { startDate } returns chapterStart } }
        }
        every { courses.membershipsInCourse(course) } returns listOf(student, lecturer).map { member ->
            mockk { every { userId } returns member.id; every { role } returns member.courseMemberships.single().role }
        }
        every { contents.studentsWhoMayWorkOn(any(), any()) } answers { if (firstArg() in locked) emptySet() else secondArg<Collection<UUID>>().toSet() }
    }

    private fun toldAfter(minutes: Int): List<NotificationEvent> {
        events.all.clear()
        jdbc.update("update media.material_notice set due_at = due_at - make_interval(mins => ?)", minutes)
        notices.tellDue()
        return events.of<NotificationEvent>()
    }

    @Test
    fun `a course hears once of a file, when a content with it is open`() {
        val content = contentIn(course)
        val record = create(type = "VIDEO", name = "Lecture 1")
        upload(record)
        lecturer.run(addToCourse(course, record))
        courseIs(published = false)
        assertThat(events.of<NotificationEvent>() + toldAfter(100)).isEmpty()
        lecturer.run(link(content, record))
        assertThat(toldAfter(0) + toldAfter(6)).isEmpty()
        courseIs(start = now.plusDays(3))
        assertThat(toldAfter(61)).isEmpty()
        courseIs(chapterStart = now.plusDays(3))
        assertThat(toldAfter(61)).isEmpty()
        courseIs()
        val notification = toldAfter(61).single()
        assertThat(notification.courseId).isEqualTo(course)
        assertThat(notification.userIds).containsExactlyInAnyOrder(student.id, lecturer.id)
        assertThat(notification.title).isEqualTo("New material: Lecture 1")
        assertThat(notification.link).isEqualTo("/courses/$course/media/$content?selectedVideo=$record")

        lecturer.run(link(content)).path("setLinkedMediaRecordsForContent").hasValue()
        lecturer.run(link(content, record)).id("setLinkedMediaRecordsForContent[0].id")
        upload(record, "video/mp4")
        assertThat(toldAfter(100)).isEmpty()
    }

    @Test
    fun `files of one content are told together, and not to students who cannot open it yet`() {
        courseIs()
        val content = contentIn(course)
        val records = listOf("Slides", "Exercises").map { create(name = it, contentIds = listOf(content)) }
        locked += content
        assertThat(toldAfter(6)).isEmpty() // no file has been uploaded
        records.forEach { upload(it) }
        val notification = toldAfter(6).single()
        assertThat(notification.userIds).containsExactly(lecturer.id)
        assertThat(notification.title).isEqualTo("New material: Week 1")
        assertThat(notification.message.split(", ")).containsExactlyInAnyOrder("Slides", "Exercises")
    }

    @Test
    fun `lists of users and of everything are for super users`() {
        val record = create()
        val forLecturer = """{ mediaRecordsForUsers(userIds: ["${lecturer.id}"]) { id } }"""
        assertThat(student.errorOf(forLecturer)).isEqualTo("NO_ACCESS")
        assertThat(student.errorOf("{ mediaRecords { id } }")).isEqualTo("NO_ACCESS")
        assertThat(lecturer.run(forLecturer).ids("mediaRecordsForUsers[0][*].id")).containsExactly(record)
        assertThat(lecturer.run("{ userMediaRecords { id } }").ids("userMediaRecords[*].id")).containsExactly(record)
        assertThat(superUser().run("{ mediaRecords { id } }").ids("mediaRecords[*].id")).containsExactly(record)
    }
}
