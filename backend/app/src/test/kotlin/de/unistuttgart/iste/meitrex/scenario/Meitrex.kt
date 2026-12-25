package de.unistuttgart.iste.meitrex.scenario

import de.unistuttgart.iste.meitrex.MeitrexApplication
import org.awaitility.Awaitility.await
import org.awaitility.core.ConditionTimeoutException
import org.springframework.beans.factory.config.BeanPostProcessor
import org.springframework.boot.builder.SpringApplicationBuilder
import org.springframework.boot.context.TypeExcludeFilter
import org.springframework.boot.graphql.autoconfigure.GraphQlSourceBuilderCustomizer
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.context.support.GenericApplicationContext
import org.springframework.core.type.classreading.MetadataReader
import org.springframework.core.type.classreading.MetadataReaderFactory
import org.springframework.graphql.execution.SchemaReport
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.jdbc.datasource.DriverManagerDataSource
import org.testcontainers.containers.GenericContainer
import org.testcontainers.containers.wait.strategy.Wait
import org.testcontainers.postgresql.PostgreSQLContainer
import org.testcontainers.utility.DockerImageName
import java.nio.file.Files
import java.sql.DriverManager
import java.time.Duration
import java.util.Base64
import java.util.UUID
import java.util.function.Supplier
import javax.sql.DataSource

private const val STORAGE_KEY = "meitrex-test"

/** Containers for the whole test JVM; Ryuk removes them. */
private val postgres by lazy {
    PostgreSQLContainer(DockerImageName.parse("pgvector/pgvector:pg18").asCompatibleSubstituteFor("postgres")).apply { start() }
}
private val rustfs by lazy {
    GenericContainer("rustfs/rustfs:1.1.0").withExposedPorts(9000)
        .withEnv(
            mapOf(
                "RUSTFS_VOLUMES" to "/data", "RUSTFS_ADDRESS" to ":9000", "RUSTFS_ACCESS_KEY" to STORAGE_KEY, "RUSTFS_SECRET_KEY" to STORAGE_KEY,
                "RUSTFS_CONSOLE_ENABLE" to "false", "RUSTFS_CHECK_UPDATE" to "false", "RUSTFS_OBS_LOG_DIRECTORY" to "",
            ),
        )
        .waitingFor(Wait.forHttp("/health/ready").forPort(9000)).apply { start() }
}

/** Objects of which the key, the metadata or the content contains one of [texts]. */
fun objectsWith(texts: Collection<String>): List<String> {
    val patterns = texts.flatMap { listOf("-e", it) }.toTypedArray()
    val files = "find /data -not -path '*/.rustfs.sys*'"
    val script = """{ $files | grep -iF "$@"; $files -type f -exec grep -liF "$@" {} +; } | sort -u"""
    val result = rustfs.execInContainer("sh", "-c", script, "sh", *patterns)
    check(result.stderr.isEmpty()) { result.stderr }
    return result.stdout.lines().filter { it.isNotBlank() }
}

/** The whole application as it is deployed, on its own database, called from outside. Only Keycloak is replaced, see [SignIn]. */
class Meitrex(private val database: String, private vararg val settings: Pair<String, Any>) : AutoCloseable {
    val statements = StatementLog()
    lateinit var schemaReport: SchemaReport
        private set
    private var context = start()

    val port: Int get() = context.environment.getRequiredProperty("local.server.port", Int::class.java)
    val jdbc: JdbcTemplate get() = context.getBean(JdbcTemplate::class.java)

    inline fun <reified T : Any> bean(): T = bean(T::class.java)
    fun <T : Any> bean(type: Class<T>): T = context.getBean(type)

    fun signIn(name: String, vararg roles: String) = Client(this, SignIn.person(name, *roles))

    private fun start(): ConfigurableApplicationContext {
        createDatabase()
        return SpringApplicationBuilder(MeitrexApplication::class.java)
            .initializers(ApplicationContextInitializer<GenericApplicationContext> { it.prepare() })
            .run(*(defaults() + settings).map { (key, value) -> "--$key=$value" }.toTypedArray())
    }

    private fun defaults() = mapOf(
        "server.port" to 0,
        "management.server.port" to 0,
        "spring.datasource.url" to postgres.jdbcUrl.replace("/${postgres.databaseName}", "/$database"),
        "spring.datasource.username" to postgres.username,
        "spring.datasource.password" to postgres.password,
        "spring.security.oauth2.resourceserver.jwt.issuer-uri" to SignIn.issuer,
        "meitrex.keycloak.server-url" to SignIn.address,
        "meitrex.storage.endpoint" to "http://${rustfs.host}:${rustfs.getMappedPort(9000)}",
        "meitrex.storage.access-key" to STORAGE_KEY,
        "meitrex.storage.secret-key" to STORAGE_KEY,
        "meitrex.docproc.enabled" to false,
        "meitrex.programming.enabled" to false,
        // scenarios count statements, so nothing may run beside them
        "meitrex.ai.background" to false,
        "meitrex.programming.maintenance" to false,
        "meitrex.media.upload-check-interval" to "PT1H",
    )

    private fun GenericApplicationContext.prepare() {
        registerBean(GraphQlSourceBuilderCustomizer::class.java, Supplier { GraphQlSourceBuilderCustomizer { it.inspectSchemaMappings { report -> schemaReport = report } } })
        registerBean(TypeExcludeFilter::class.java, Supplier { ModuleTestSupport() })
        registerBean("statementLog", BeanPostProcessor::class.java, Supplier {
            object : BeanPostProcessor {
                override fun postProcessAfterInitialization(bean: Any, name: String) = if (bean is DataSource) statements.watch(bean) else bean
            }
        })
    }

    /** `:testing` is for tests of single modules, but lies below the package that the application scans. */
    private class ModuleTestSupport : TypeExcludeFilter() {
        override fun match(reader: MetadataReader, factory: MetadataReaderFactory) =
            reader.classMetadata.className.startsWith("de.unistuttgart.iste.meitrex.testing.")

        override fun equals(other: Any?) = other is ModuleTestSupport
        override fun hashCode() = 1
    }

    private fun createDatabase() =
        DriverManager.getConnection(postgres.jdbcUrl, postgres.username, postgres.password).use { connection ->
            val exists = connection.createStatement().executeQuery("select from pg_database where datname = '$database'").next()
            if (!exists) connection.createStatement().execute("create database $database")
        }

    /** Stops the application; what [whileStopped] does to the database is what the next start finds. */
    fun restart(whileStopped: (JdbcTemplate) -> Unit) {
        context.close()
        val source = DriverManagerDataSource(
            postgres.jdbcUrl.replace("/${postgres.databaseName}", "/$database"), postgres.username, postgres.password,
        )
        whileStopped(JdbcTemplate(source))
        context = start()
    }

    private val stuck = mutableSetOf<UUID>()

    /** Waits until every listener is done with every event, and with those it published itself. What gets stuck fails only one test. */
    fun settle() {
        fun open() = jdbc.queryForList("select id, listener_id, status, serialized_event from platform.event_publication").filter { it["id"] !in stuck }
        try {
            await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(50)).until { open().isEmpty() }
        } catch (_: ConditionTimeoutException) {
            val left = open()
            left.mapTo(stuck) { it["id"] as UUID }
            throw AssertionError("These listeners have not finished:\n" + left.joinToString("\n"))
        }
    }

    override fun close() = context.close()

    companion object {
        /** Shared by the scenarios, which keep apart by having their own courses and people. */
        val shared: Meitrex by lazy {
            Meitrex(
                "shared",
                "meitrex.programming.enabled" to true,
                "meitrex.programming.repositories-path" to Files.createTempDirectory("meitrex-git"),
                "meitrex.programming.token-key" to Base64.getEncoder().encodeToString(ByteArray(32) { it.toByte() }),
                "meitrex.programming.agent-secret" to UUID.randomUUID(),
            )
        }
    }
}
