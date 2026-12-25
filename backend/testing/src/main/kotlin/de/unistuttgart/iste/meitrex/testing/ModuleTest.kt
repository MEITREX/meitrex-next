package de.unistuttgart.iste.meitrex.testing

import de.unistuttgart.iste.meitrex.contracts.LoggedInUser
import de.unistuttgart.iste.meitrex.contracts.event.DomainEvent
import de.unistuttgart.iste.meitrex.generated.dto.UserRoleInCourse
import de.unistuttgart.iste.meitrex.platform.security.CURRENT_USER
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.test.context.TestConfiguration
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.context.annotation.Bean
import org.springframework.context.annotation.Import
import org.springframework.context.event.EventListener
import org.springframework.graphql.ExecutionGraphQlService
import org.springframework.graphql.test.tester.ExecutionGraphQlServiceTester
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.security.oauth2.jwt.BadJwtException
import org.springframework.security.oauth2.jwt.JwtDecoder
import org.springframework.stereotype.Component
import org.springframework.test.context.TestExecutionListeners
import org.springframework.test.context.TestExecutionListeners.MergeMode
import org.springframework.test.context.TestContext
import org.springframework.test.context.support.AbstractTestExecutionListener
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.time.OffsetDateTime
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

/**
 * Starts one module with the platform on a real Postgres. The module's own `TestApplication` is found by package.
 * Contracts of other modules are not there: provide them with `@MockkBean`. Tables are emptied after each test.
 */
@Target(AnnotationTarget.CLASS)
@Retention(AnnotationRetention.RUNTIME)
@SpringBootTest(properties = ["meitrex.settings.cache-seconds=0"]) // tables are emptied between tests, so nothing may be cached
@Import(ModuleTestConfiguration::class)
@TestExecutionListeners(ClearDatabase::class, mergeMode = MergeMode.MERGE_WITH_DEFAULTS)
annotation class ModuleTest

@TestConfiguration(proxyBeanMethods = false)
class ModuleTestConfiguration {
    @Bean
    @ServiceConnection
    fun postgres(): PostgreSQLContainer = sharedPostgres

    @Bean
    fun jwtDecoder() = JwtDecoder { throw BadJwtException("module tests pass the user directly") }

    @Bean
    fun api(service: ExecutionGraphQlService) = GraphQlApi(service)

    @Bean
    fun publishedEvents() = PublishedEvents()

    private companion object {
        /** One container for the whole test JVM. The first context to close must not stop it for the others; Ryuk removes it. */
        val sharedPostgres: PostgreSQLContainer =
            object : PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres")) {
                override fun stop() = Unit
            }
    }
}

/** Runs GraphQL documents as a given user, without HTTP. */
class GraphQlApi(private val service: ExecutionGraphQlService) {
    fun asUser(user: LoggedInUser): ExecutionGraphQlServiceTester = ExecutionGraphQlServiceTester.builder(service)
        .configureExecutionInput { _, builder -> builder.graphQLContext(mapOf(CURRENT_USER to user)).build() }
        .build()
}

/** Every domain event published since the test started. */
class PublishedEvents {
    val all = CopyOnWriteArrayList<DomainEvent>()

    @EventListener
    fun on(event: DomainEvent) {
        all += event
    }

    final inline fun <reified T : DomainEvent> of(): List<T> = all.filterIsInstance<T>()
}

class ClearDatabase : AbstractTestExecutionListener() {
    override fun afterTestMethod(testContext: TestContext) {
        val context = testContext.applicationContext
        val jdbc = context.getBean(JdbcTemplate::class.java)
        val tables = jdbc.queryForList(
            """select format('%I.%I', schemaname, tablename) from pg_tables
               where schemaname not in ('pg_catalog', 'information_schema') and tablename <> 'flyway_schema_history'""",
            String::class.java,
        )
        if (tables.isNotEmpty()) jdbc.execute("truncate ${tables.joinToString()} cascade")
        context.getBean(PublishedEvents::class.java).all.clear()
    }
}

fun testUser(id: UUID = UUID.randomUUID(), vararg memberships: LoggedInUser.CourseMembership, realmRoles: Set<LoggedInUser.RealmRole> = emptySet()) =
    LoggedInUser(id, "test", "Test", "User", "tester", memberships.toList(), realmRoles)

fun userInCourse(courseId: UUID, role: UserRoleInCourse = UserRoleInCourse.STUDENT, id: UUID = UUID.randomUUID()) =
    testUser(id, membership(courseId, role))

fun membership(courseId: UUID, role: UserRoleInCourse = UserRoleInCourse.STUDENT) = LoggedInUser.CourseMembership(
    courseId, role, published = true, startDate = OffsetDateTime.now().minusDays(1), endDate = OffsetDateTime.now().plusDays(1),
)

fun superUser(id: UUID = UUID.randomUUID()) = testUser(id, realmRoles = setOf(LoggedInUser.RealmRole.SUPER_USER))
