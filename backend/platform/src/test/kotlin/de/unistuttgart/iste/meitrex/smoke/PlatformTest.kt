package de.unistuttgart.iste.meitrex.smoke

import com.ninjasquad.springmockk.MockkBean
import de.unistuttgart.iste.meitrex.contracts.course.CourseApi
import de.unistuttgart.iste.meitrex.contracts.event.ContentProgressedEvent
import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.contracts.event.NotificationEvent
import de.unistuttgart.iste.meitrex.contracts.event.ServerSource
import de.unistuttgart.iste.meitrex.contracts.event.UserDataDeletionEvent
import de.unistuttgart.iste.meitrex.contracts.user.UserApi
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.event.DomainEvents
import de.unistuttgart.iste.meitrex.platform.event.EventRetries
import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsContribution
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.isReached
import de.unistuttgart.iste.meitrex.testing.GraphQlApi
import de.unistuttgart.iste.meitrex.testing.ModuleTest
import de.unistuttgart.iste.meitrex.testing.PublishedEvents
import de.unistuttgart.iste.meitrex.testing.superUser
import de.unistuttgart.iste.meitrex.testing.userInCourse
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.awaitility.Awaitility.await
import org.junit.jupiter.api.Test
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.context.annotation.Bean
import org.springframework.graphql.data.method.annotation.Argument
import org.springframework.graphql.data.method.annotation.QueryMapping
import org.springframework.graphql.data.method.annotation.SubscriptionMapping
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.modulith.events.core.EventSerializer
import org.springframework.scheduling.TaskScheduler
import org.springframework.stereotype.Component
import org.springframework.stereotype.Controller
import org.springframework.test.context.TestPropertySource
import org.springframework.transaction.support.TransactionTemplate
import reactor.core.publisher.Flux
import java.time.Duration
import java.time.OffsetDateTime
import java.time.ZoneOffset
import java.util.UUID
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

val COLOURS = BooleanSetting("smoke.colours", "Colours", "Whether there are colours.", default = true, overridableInCourse = true, public = true)
val FEATURE = BooleanSetting("smoke.feature", "Feature", "A feature.", default = true, overridableInCourse = true, globalOffWins = true)
val LIMIT = IntSetting("smoke.limit", "Limit", "Costs something.", default = 100, range = 10..1000, zeroMeansNoLimit = true, courseValueBySuperUserOnly = true)
val PINNED = BooleanSetting("smoke.pinned", "Pinned", "Fixed by the deployment.", default = true)

@SpringBootApplication
class SmokeApplication {
    @Bean
    fun smokeSettings() = SettingsContribution(COLOURS, FEATURE, LIMIT, PINNED)
}

@Component
class Listener {
    val seen = CopyOnWriteArrayList<UUID>()

    @Volatile
    var failures = 0

    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        seen += event.courseId
        if (failures > 0) {
            failures--
            error("not now")
        }
    }
}

/** Borrows a few fields of modules that are not there. */
@Controller
class SmokeResolvers(private val jdbc: JdbcTemplate) {
    val running = AtomicInteger()
    val most = AtomicInteger()
    val release = CountDownLatch(1)

    @QueryMapping("PlayerHexadScoreExists")
    fun waits(@Argument userId: UUID): Boolean {
        most.accumulateAndGet(running.incrementAndGet(), ::maxOf)
        release.await()
        running.decrementAndGet()
        return true
    }

    @QueryMapping("countUnread")
    fun takesLong(@Argument userId: UUID): Int = jdbc.queryForObject("select 1 from pg_sleep(5)", Int::class.java)!!

    @SubscriptionMapping("proactiveFeedbackAdded")
    fun neverEnds(@Argument userId: UUID): Flux<Map<String, String>> = Flux.just(mapOf("feedbackText" to "hello")).concatWith(Flux.never())

    @SubscriptionMapping("tutorTurn")
    fun startsSlowly(@Argument turnId: UUID): Flux<Any> = Flux.just(jdbc.queryForObject("select 1 from pg_sleep(5)", Int::class.java)!!)
}

@ModuleTest
@TestPropertySource(properties = ["meitrex.settings.pinned[smoke.pinned]=false", "meitrex.events.retry-delay=100ms"])
class PlatformTest(
    @Autowired val settings: SettingsService,
    @Autowired val api: GraphQlApi,
    @Autowired val events: DomainEvents,
    @Autowired val published: PublishedEvents,
    @Autowired val listener: Listener,
    @Autowired val jdbc: JdbcTemplate,
    @Autowired val serializer: EventSerializer,
    @Autowired val scheduler: TaskScheduler,
    @Autowired val transactions: TransactionTemplate,
    @Autowired val retries: EventRetries,
) {
    @MockkBean
    lateinit var courses: CourseApi

    @MockkBean
    lateinit var users: UserApi

    private fun update(value: Boolean, key: String = COLOURS.key, courseId: UUID? = null) =
        """mutation { updateSetting(key: "$key", value: $value${courseId?.let { ", courseId: \"$it\"" }.orEmpty()}) { value overriddenInCourse } }"""

    @Test
    fun `a value read while it is being changed is not kept`() {
        val course = UUID.randomUUID()
        fun readByOthers() = CompletableFuture.supplyAsync { settings.get(COLOURS, course) }.get(10, TimeUnit.SECONDS)
        transactions.executeWithoutResult {
            settings.set(COLOURS.key, false, course)
            assertThat(readByOthers()).isTrue()
        }
        assertThat(readByOthers()).isFalse()
        transactions.executeWithoutResult {
            settings.reset(COLOURS.key, course)
            assertThat(settings.get(COLOURS, course)).isTrue()
            it.setRollbackOnly()
        }
        assertThat(readByOthers()).isFalse()
    }

    @Test
    fun `a course override wins over the global value`() {
        val course = UUID.randomUUID()
        api.asUser(superUser()).document(update(false)).execute().path("updateSetting.value").entity(Boolean::class.java).isEqualTo(false)
        api.asUser(userInCourse(course, UserRoleInCourse.ADMINISTRATOR)).document(update(true, courseId = course)).execute()
            .path("updateSetting.overriddenInCourse").entity(Boolean::class.java).isEqualTo(true)
        assertThat(settings.get(COLOURS)).isFalse()
        assertThat(settings.get(COLOURS, course)).isTrue()
    }

    @Test
    fun `a course cannot switch on a feature that is off everywhere`() {
        val course = UUID.randomUUID()
        settings.set(FEATURE.key, false, course)
        assertThat(settings.get(FEATURE, course)).isFalse()
        settings.set(FEATURE.key, true, course)
        settings.set(FEATURE.key, false, null)
        assertThat(settings.get(FEATURE, course)).isFalse()
    }

    @Test
    fun `the settings of a course go with it`() {
        val (deleted, kept) = List(2) { UUID.randomUUID() }.onEach { settings.set(COLOURS.key, false, it) }
        events.publish(CourseChangeEvent(deleted, CrudOperation.DELETE))
        await().atMost(Duration.ofSeconds(5)).untilAsserted { assertThat(settings.isOverridden(COLOURS, deleted)).isFalse() }
        assertThat(settings.isOverridden(COLOURS, kept)).isTrue()
    }

    @Test
    fun `students cannot change settings and nobody changes a pinned one`() {
        val course = UUID.randomUUID()
        api.asUser(userInCourse(course)).document(update(false, courseId = course)).execute().errors()
            .satisfy { assertThat(it.single().extensions["exception"]).isEqualTo("NoAccessToCourseException") }
        api.asUser(superUser()).document(update(true, key = PINNED.key)).execute().errors()
            .satisfy { assertThat(it.single().message).contains("fixed by the deployment") }
        assertThat(settings.get(PINNED)).isFalse()
    }

    @Test
    fun `only super users give a course another limit, and its administrators see it`() {
        val course = UUID.randomUUID()
        val lecturer = userInCourse(course, UserRoleInCourse.ADMINISTRATOR)
        fun change(value: Int) = """mutation { updateSetting(key: "${LIMIT.key}", value: $value, courseId: "$course") { value } }"""
        fun seen() = api.asUser(lecturer).document("""{ adminSettings(courseId: "$course") { key value globalValue overriddenInCourse courseValueBySuperUserOnly zeroMeansNoLimit } }""")
            .execute().path("adminSettings[?(@.key == '${LIMIT.key}')]")
        for (forbidden in listOf(change(1000), """mutation { resetSetting(key: "${LIMIT.key}", courseId: "$course") { value } }""")) {
            api.asUser(lecturer).document(forbidden).execute().errors().satisfy { assertThat(it).hasSize(1) }
        }
        assertThat(settings.get(LIMIT, course)).isEqualTo(100)

        api.asUser(superUser()).document(change(1000)).executeAndVerify()
        seen().matchesJson("""[{"key": "${LIMIT.key}", "value": 1000, "globalValue": 100, "overriddenInCourse": true, "courseValueBySuperUserOnly": true, "zeroMeansNoLimit": true}]""")
        assertThat(settings.get(LIMIT)).isEqualTo(100)
        assertThat(listOf(999L, 1000L).map { settings.isReached(LIMIT, it, course) }).containsExactly(false, true)
    }

    @Test
    fun `a limit is switched off with 0 but never so low that nobody can work`() {
        for (tooLow in listOf(1, 9, 1001, -1)) assertThatThrownBy { settings.set(LIMIT.key, tooLow, null) }.isInstanceOf(InvalidInputException::class.java)
        settings.set(LIMIT.key, 10, null)
        assertThat(settings.isReached(LIMIT, 10)).isTrue()
        settings.set(LIMIT.key, 0, null)
        assertThat(settings.isReached(LIMIT, Long.MAX_VALUE)).isFalse()
    }

    @Test
    fun `events reach listeners and leave nothing behind`() {
        val course = UUID.randomUUID()
        events.publish(CourseChangeEvent(course, CrudOperation.CREATE))
        assertThat(published.of<CourseChangeEvent>()).hasSize(1)
        await().atMost(Duration.ofSeconds(5)).untilAsserted {
            assertThat(listener.seen).contains(course)
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
    }

    @Test
    fun `a listener that fails is called again until it succeeds`() {
        val course = UUID.randomUUID()
        listener.failures = 2
        events.publish(CourseChangeEvent(course, CrudOperation.CREATE))
        await().atMost(Duration.ofSeconds(10)).untilAsserted {
            assertThat(listener.seen.count { it == course }).isEqualTo(3)
            assertThat(jdbc.queryForObject("select count(*) from platform.event_publication", Int::class.java)).isZero()
        }
    }

    @Test
    fun `a slow job does not hold up the others`() {
        val release = CountDownLatch(1)
        val other = CountDownLatch(1)
        val slow = scheduler.scheduleWithFixedDelay({ release.await() }, Duration.ofMillis(10))
        val quick = scheduler.scheduleWithFixedDelay({ other.countDown() }, Duration.ofMillis(10))
        try {
            assertThat(other.await(5, TimeUnit.SECONDS)).isTrue()
        } finally {
            release.countDown()
            slow.cancel(false)
            quick.cancel(false)
        }
    }

    @Test
    fun `events that were given up are deleted after a while, but not unfinished deletions of users`() {
        fun insert(type: Class<*>, days: Int, status: String = "ABANDONED") = UUID.randomUUID().also {
            jdbc.update(
                """insert into platform.event_publication (id, listener_id, event_type, serialized_event, publication_date, status, completion_attempts)
                   values (?, 'test', ?, '{}', now() - make_interval(days => ?), ?, 24)""",
                it, type.name, days, status,
            )
        }
        val old = insert(CourseChangeEvent::class.java, 31)
        val kept = listOf(insert(CourseChangeEvent::class.java, 29), insert(UserDataDeletionEvent::class.java, 31))
        retries.deleteAbandoned()
        val left = jdbc.queryForList("select id from platform.event_publication where listener_id = 'test'", UUID::class.java)
        assertThat(left).containsExactlyInAnyOrderElementsOf(kept).doesNotContain(old)
        jdbc.update("delete from platform.event_publication where listener_id = 'test'")
    }

    @Test
    fun `stored events can be read back after a crash`() {
        val id = UUID.randomUUID()
        val events = listOf(
            CourseChangeEvent(id, CrudOperation.UPDATE),
            ContentProgressedEvent(id, id, success = true, correctness = 0.5, responses = listOf(ContentProgressedEvent.Response(id, 1f))),
            NotificationEvent(null, listOf(id), ServerSource.QUIZ, "t", null, "m", OffsetDateTime.now(ZoneOffset.UTC).withNano(0)),
        )
        events.forEach { event ->
            assertThat(serializer.deserialize(serializer.serialize(event), event.javaClass)).isEqualTo(event)
        }
    }
}
