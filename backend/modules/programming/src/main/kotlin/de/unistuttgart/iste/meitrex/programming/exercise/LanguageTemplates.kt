package de.unistuttgart.iste.meitrex.programming.exercise

import de.unistuttgart.iste.meitrex.contracts.programming.BuildProtocol
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import de.unistuttgart.iste.meitrex.programming.ProgrammingProperties
import de.unistuttgart.iste.meitrex.programming.ProgrammingSettings
import de.unistuttgart.iste.meitrex.programming.json
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.stereotype.Component
import org.yaml.snakeyaml.LoaderOptions
import org.yaml.snakeyaml.Yaml
import org.yaml.snakeyaml.constructor.SafeConstructor
import java.net.URLDecoder

/** The content of `template.yaml`. */
data class LanguageTemplate(
    val id: String,
    val name: String,
    val image: String,
    val phases: List<BuildProtocol.Phase>,
    val assignmentPaths: List<String>,
    val hiddenTests: String? = null,
    val timeoutSeconds: Int,
    val cpuMillis: Int,
    val memoryMb: Int,
    val eduideTemplate: String? = null,
)

enum class TemplateTree { TEMPLATE, SOLUTION, TESTS }

/** Starting points for exercises: `<id>/template.yaml` beside the directories `template`, `solution` and `tests`. A language needs no code. */
@Component
class LanguageTemplates(private val properties: ProgrammingProperties, private val settings: SettingsService) {
    private val resolver = PathMatchingResourcePatternResolver()
    private val locations = listOfNotNull("classpath:programming/templates", properties.templatesDir?.toAbsolutePath()?.toUri()?.toString()?.trimEnd('/'))

    /** By id; a template in the configured directory replaces a built-in one. */
    private val all: Map<String, Pair<String, LanguageTemplate>> = locations.flatMap { location ->
        resolver.getResources("$location/*/template.yaml").map { resource ->
            val id = resource.url.toString().substringBeforeLast('/').substringAfterLast('/')
            val content = resource.inputStream.use { Yaml(SafeConstructor(LoaderOptions())).load<Map<String, Any>>(it) }
            id to ("$location/$id" to json.convertValue(content + ("id" to id), LanguageTemplate::class.java))
        }
    }.toMap()

    /** Those that administrators offer for new exercises. */
    fun offered(): List<LanguageTemplate> {
        val chosen = settings.get(ProgrammingSettings.LANGUAGES).split(',').map { it.trim() }.filter { it.isNotEmpty() }
        return all.values.map { it.second }.filter { chosen.isEmpty() || it.id in chosen }.sortedBy { it.name }
    }

    fun byId(id: String): LanguageTemplate? = all[id]?.second

    fun offeredById(id: String) = offered().find { it.id == id } ?: throw InvalidInputException("There is no language template $id.")

    /** Paths and contents. A leading `dot_` of a name stands for a dot, because build tools leave files like `.gitignore` out of resources. */
    fun files(id: String, tree: TemplateTree): Map<String, ByteArray> {
        val directory = all.getValue(id).first + "/" + tree.name.lowercase()
        val marker = "/$id/${tree.name.lowercase()}/"
        return resolver.getResources("$directory/**").filter { !it.url.toString().endsWith("/") && it.isReadable }.associate { resource ->
            val path = URLDecoder.decode(resource.url.toString().substringAfterLast(marker).replace("+", "%2B"), Charsets.UTF_8)
            path.split('/').joinToString("/") { it.replace(Regex("^dot_"), ".") } to resource.inputStream.use { it.readBytes() }
        }
    }

    fun eduideTemplate(id: String): String? = properties.eduide.templates.entries.find { plain(it.key) == plain(id) }?.value ?: byId(id)?.eduideTemplate

    private fun plain(id: String) = id.replace("-", "").lowercase()
}
