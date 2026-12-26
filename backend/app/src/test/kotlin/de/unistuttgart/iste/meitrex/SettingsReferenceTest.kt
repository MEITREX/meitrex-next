package de.unistuttgart.iste.meitrex

import de.unistuttgart.iste.meitrex.platform.settings.BooleanSetting
import de.unistuttgart.iste.meitrex.platform.settings.DecimalSetting
import de.unistuttgart.iste.meitrex.platform.settings.IntSetting
import de.unistuttgart.iste.meitrex.platform.settings.Setting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.platform.settings.TextSetting
import de.unistuttgart.iste.meitrex.scenario.Meitrex
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.SerializationFeature
import tools.jackson.databind.json.JsonMapper
import kotlin.io.path.Path
import kotlin.io.path.readText
import kotlin.io.path.writeText

/** The documentation shows docs/reference/settings.json. With UPDATE_DOCS=1 in the environment this test writes it again. */
class SettingsReferenceTest {
    private val file = Path("../../docs/reference/settings.json")

    @Test
    fun `the documented settings are those of the application`() {
        val settings = Meitrex.shared.bean<SettingsService>().all.map { describe(it) }
        val current = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build()
            .writeValueAsString(settings).replace("\r\n", "\n") + "\n"
        if (System.getenv("UPDATE_DOCS") == "1") file.writeText(current)
        assertThat(file.readText())
            .withFailMessage("Settings have changed. Write %s again: UPDATE_DOCS=1 ./gradlew :app:test --tests '*SettingsReferenceTest'", file.normalize())
            .isEqualTo(current)
    }

    private fun <T : Any> describe(setting: Setting<T>): Map<String, Any?> = linkedMapOf(
        "key" to setting.key,
        "label" to setting.label,
        "description" to setting.description,
        "type" to setting.type.name,
        "default" to setting.write(setting.default),
        "options" to setting.options.ifEmpty { null },
        "minimum" to ((setting as? IntSetting)?.range?.first ?: (setting as? DecimalSetting)?.range?.start),
        "maximum" to (
            (setting as? IntSetting)?.range?.last?.takeIf { it != Int.MAX_VALUE }
                ?: (setting as? DecimalSetting)?.range?.endInclusive?.takeIf { it != Double.MAX_VALUE }
            ),
        "zeroMeansNoLimit" to (setting as? IntSetting)?.zeroMeansNoLimit?.takeIf { it },
        "maxLength" to (setting as? TextSetting)?.maxLength,
        "perCourse" to setting.overridableInCourse,
        "courseValueBySuperUserOnly" to setting.courseValueBySuperUserOnly.takeIf { it },
        "globalOffWins" to ((setting as? BooleanSetting)?.globalOffWins ?: false),
    ).filterValues { it != null }
}
