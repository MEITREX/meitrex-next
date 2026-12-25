package de.unistuttgart.iste.meitrex.platform.settings

import de.unistuttgart.iste.meitrex.contracts.event.CourseChangeEvent
import de.unistuttgart.iste.meitrex.contracts.event.CrudOperation
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.error.MeitrexNotFoundException
import org.springframework.boot.context.properties.ConfigurationProperties
import org.springframework.jdbc.core.JdbcTemplate
import org.springframework.modulith.events.ApplicationModuleListener
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import tools.jackson.databind.json.JsonMapper
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong

@ConfigurationProperties("meitrex.settings")
data class SettingsProperties(
    /** Values the deployment fixes, by setting key. Administrators see them but cannot change them. */
    val pinned: Map<String, String> = emptyMap(),
    /** How long a replica may keep using a value another replica has changed. */
    val cacheSeconds: Long = 10,
)

/** Reads settings. Precedence: pinned by the deployment, course override, global value, default. */
@Service
class SettingsService(
    contributions: List<SettingsContribution>,
    private val properties: SettingsProperties,
    private val jdbc: JdbcTemplate,
    private val json: JsonMapper,
) {
    val all: List<Setting<*>> = contributions.flatMap { it.settings.toList() }.sortedBy { it.key }
    private val byKey = all.associateBy { it.key }
    private val cache = ConcurrentHashMap<UUID, Cached>()
    private val changes = AtomicLong()

    init {
        require(byKey.size == all.size) { "Setting keys are not unique: ${all.groupBy { it.key }.filter { it.value.size > 1 }.keys}" }
        val unknown = properties.pinned.keys - byKey.keys
        require(unknown.isEmpty()) { "meitrex.settings.pinned names unknown settings: $unknown" }
        properties.pinned.forEach { (key, value) -> byKey.getValue(key).read(value) } // fail at startup, not on first use
    }

    fun <T : Any> get(setting: Setting<T>, courseId: UUID? = null): T {
        properties.pinned[setting.key]?.let { return setting.read(it) }
        val global = stored(GLOBAL)[setting.key]?.let { setting.read(it) } ?: setting.default
        if (courseId == null || !setting.overridableInCourse) return global
        if (setting is BooleanSetting && setting.globalOffWins && global == false) return global
        return stored(courseId)[setting.key]?.let { setting.read(it) } ?: global
    }

    fun find(key: String): Setting<*> = byKey[key] ?: throw MeitrexNotFoundException("Setting", key)

    fun isPinned(setting: Setting<*>) = setting.key in properties.pinned

    fun isOverridden(setting: Setting<*>, courseId: UUID) = setting.key in stored(courseId)

    /** The caller has checked that the user may do this. */
    @Transactional
    fun set(key: String, raw: Any?, courseId: UUID?) {
        val setting = changeable(key, courseId)
        val value = normalize(setting, raw)
        jdbc.update(
            """insert into platform.setting (scope, key, value) values (?, ?, ?::jsonb)
               on conflict (scope, key) do update set value = excluded.value, updated_at = now()""",
            courseId ?: GLOBAL, key, json.writeValueAsString(value),
        )
        forget(courseId ?: GLOBAL)
    }

    @Transactional
    fun reset(key: String, courseId: UUID?) {
        changeable(key, courseId)
        jdbc.update("delete from platform.setting where scope = ? and key = ?", courseId ?: GLOBAL, key)
        forget(courseId ?: GLOBAL)
    }

    /** The settings of a course go with it. */
    @ApplicationModuleListener
    fun on(event: CourseChangeEvent) {
        if (event.operation != CrudOperation.DELETE) return
        jdbc.update("delete from platform.setting where scope = ?", event.courseId)
        forget(event.courseId)
    }

    private fun changeable(key: String, courseId: UUID?): Setting<*> {
        val setting = find(key)
        if (isPinned(setting)) throw InvalidInputException("The setting $key is fixed by the deployment.")
        if (courseId != null && !setting.overridableInCourse) throw InvalidInputException("The setting $key cannot be changed for one course.")
        return setting
    }

    private fun <T : Any> normalize(setting: Setting<T>, raw: Any?): Any = setting.write(setting.read(raw))

    /** Now, for the rest of this transaction, and again at its end, because others may read the old value until then. */
    private fun forget(scope: UUID) {
        fun drop() {
            changes.incrementAndGet()
            cache.remove(scope)
        }
        drop()
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return
        TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
            override fun afterCompletion(status: Int) = drop()
        })
    }

    private fun stored(scope: UUID): Map<String, Any> {
        val now = System.nanoTime()
        val before = changes.get()
        cache[scope]?.takeIf { now - it.loadedAt < properties.cacheSeconds * 1_000_000_000 }?.let { return it.values }
        val values = mutableMapOf<String, Any>()
        jdbc.query("select key, value::text from platform.setting where scope = ?", { row ->
            values[row.getString(1)] = json.readValue(row.getString(2), Any::class.java)
        }, scope)
        cache[scope] = Cached(values, now)
        if (changes.get() != before) cache.remove(scope) // may have been read before the change
        return values
    }

    private class Cached(val values: Map<String, Any>, val loadedAt: Long)

    private companion object {
        /** Scope of values that hold for the whole installation. */
        val GLOBAL = UUID(0, 0)
    }
}
