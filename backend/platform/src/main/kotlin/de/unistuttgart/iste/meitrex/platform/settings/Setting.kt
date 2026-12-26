package de.unistuttgart.iste.meitrex.platform.settings

import de.unistuttgart.iste.meitrex.generated.dto.SettingType
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import java.util.UUID
import kotlin.enums.EnumEntries

/**
 * Something administrators can configure at run time. Declare settings as constants in the module that reads them and
 * register them with a [SettingsContribution] bean. The key starts with the module: "gamification.quests.enabled".
 */
sealed class Setting<T : Any>(
    val key: String,
    val label: String,
    val description: String,
    val default: T,
    val type: SettingType,
    /** Course administrators may set another value for their course. */
    val overridableInCourse: Boolean,
    /** Every signed-in user can read the value, because the user interface depends on it. */
    val public: Boolean,
) {
    val category: String get() = key.substringBefore('.')

    /** Only super users may set another value for a course, because it costs something. Its administrators see the value. */
    open val courseValueBySuperUserOnly: Boolean get() = false
    open val options: List<String> get() = emptyList()

    /** Turns a JSON-like value (Boolean, Number, String, List) into [T], or throws [InvalidInputException]. */
    abstract fun read(raw: Any?): T
    open fun write(value: T): Any = value

    protected fun invalid(raw: Any?): Nothing = throw InvalidInputException("\"$raw\" is not a valid value for the setting $key.")
}

class BooleanSetting(
    key: String,
    label: String,
    description: String,
    default: Boolean,
    overridableInCourse: Boolean = false,
    public: Boolean = false,
    /** Switches a feature: off for the whole installation means off in every course, whatever the course has chosen. */
    val globalOffWins: Boolean = false,
) : Setting<Boolean>(key, label, description, default, SettingType.BOOLEAN, overridableInCourse, public) {
    override fun read(raw: Any?) = raw as? Boolean ?: raw?.toString()?.toBooleanStrictOrNull() ?: invalid(raw)
}

class IntSetting(
    key: String,
    label: String,
    description: String,
    default: Int,
    val range: IntRange = 0..Int.MAX_VALUE,
    overridableInCourse: Boolean = false,
    public: Boolean = false,
    /** For limits: 0 is allowed besides [range] and switches the limit off, see [isReached]. */
    val zeroMeansNoLimit: Boolean = false,
    override val courseValueBySuperUserOnly: Boolean = false,
) : Setting<Int>(key, label, description, default, SettingType.INTEGER, overridableInCourse || courseValueBySuperUserOnly, public) {
    override fun read(raw: Any?) = raw?.toString()?.toBigDecimalOrNull()?.let { runCatching { it.intValueExact() }.getOrNull() }
        ?.takeIf { it in range || zeroMeansNoLimit && it == 0 } ?: invalid(raw)
}

/** Whether the limit leaves no room for one more. */
fun SettingsService.isReached(limit: IntSetting, used: Long, courseId: UUID? = null): Boolean =
    get(limit, courseId).let { used >= it && !(limit.zeroMeansNoLimit && it == 0) }

class DecimalSetting(
    key: String,
    label: String,
    description: String,
    default: Double,
    val range: ClosedFloatingPointRange<Double> = 0.0..Double.MAX_VALUE,
    overridableInCourse: Boolean = false,
    public: Boolean = false,
) : Setting<Double>(key, label, description, default, SettingType.DECIMAL, overridableInCourse, public) {
    override fun read(raw: Any?) = raw?.toString()?.toDoubleOrNull()?.takeIf { it in range } ?: invalid(raw)
}

class TextSetting(
    key: String,
    label: String,
    description: String,
    default: String = "",
    val maxLength: Int = 10_000,
    overridableInCourse: Boolean = false,
    public: Boolean = false,
) : Setting<String>(key, label, description, default, SettingType.TEXT, overridableInCourse, public) {
    override fun read(raw: Any?) = raw?.toString()?.takeIf { it.length <= maxLength } ?: invalid(raw)
}

class ChoiceSetting<E : Enum<E>>(
    key: String,
    label: String,
    description: String,
    default: E,
    private val entries: EnumEntries<E>,
    overridableInCourse: Boolean = false,
    public: Boolean = false,
) : Setting<E>(key, label, description, default, SettingType.CHOICE, overridableInCourse, public) {
    override val options get() = entries.map { it.name }
    override fun read(raw: Any?) = entries.find { it.name == raw?.toString() } ?: invalid(raw)
    override fun write(value: E): Any = value.name
}

class MultiChoiceSetting<E : Enum<E>>(
    key: String,
    label: String,
    description: String,
    default: Set<E>,
    private val entries: EnumEntries<E>,
    overridableInCourse: Boolean = false,
    public: Boolean = false,
) : Setting<Set<E>>(key, label, description, default, SettingType.MULTI_CHOICE, overridableInCourse, public) {
    override val options get() = entries.map { it.name }
    override fun read(raw: Any?): Set<E> {
        // a deployment pins the value as text: "QUESTS,ITEMS"
        val names = when (raw) {
            is Collection<*> -> raw.map { it.toString() }
            is String -> raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            else -> invalid(raw)
        }
        return names.map { name -> entries.find { it.name == name } ?: invalid(raw) }.toSet()
    }
    override fun write(value: Set<E>): Any = value.map { it.name }
}

/** A value for `publicSettings` that is worked out from several settings or from the deployment, such as "the tutor is available". */
interface ComputedPublicSetting {
    val key: String
    fun value(courseId: UUID?): Any
}

/** A bean of this type adds the settings of a module. */
class SettingsContribution(vararg val settings: Setting<*>)
