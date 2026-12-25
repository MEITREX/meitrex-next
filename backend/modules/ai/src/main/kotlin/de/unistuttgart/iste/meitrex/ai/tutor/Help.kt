package de.unistuttgart.iste.meitrex.ai.tutor

import de.unistuttgart.iste.meitrex.platform.settings.ComputedPublicSetting
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import org.slf4j.LoggerFactory
import org.springframework.core.io.support.PathMatchingResourcePatternResolver
import org.springframework.stereotype.Component
import java.util.UUID

/** How to use MEITREX: the pages of the manual for students, which the build copies from `docs/guide/student`. */
@Component
class Help(private val settings: SettingsService, private val computed: List<ComputedPublicSetting>) {
    private class Page(val title: String, val text: String)

    /** By topic, which is the name of the file. */
    private val pages: Map<String, Page> = PathMatchingResourcePatternResolver().getResources("classpath:ai/help/*.md").sortedBy { it.filename }.associate {
        val text = withoutSiteSyntax(it.inputStream.use { stream -> stream.readBytes().decodeToString() })
        it.filename!!.removeSuffix(".md") to Page(text.lineSequence().first().removePrefix("# "), text)
    }

    val topics: Set<String> get() = pages.keys
    val overview: String = pages.entries.joinToString("; ") { (topic, page) -> "$topic: ${page.title}" }

    init {
        val unknown = SWITCHES.keys.filter { key -> computed.none { it.key == key } && settings.all.none { it.key == key } }
        if (unknown.isNotEmpty()) LoggerFactory.getLogger(javaClass).warn("The tutor explains these features even if they are off, because there is no such setting: {}", unknown)
    }

    /** Null if there is no such topic. [courseIds]: where the student may use a feature; it is off if it is off in all of them. */
    fun page(topic: String, courseIds: List<UUID>): String? {
        val page = pages[topic] ?: return null
        val off = SWITCHES.filterKeys { key -> courseIds.ifEmpty { listOf(null) }.none { isOn(key, it) } }
        PAGE_SWITCHES[topic]?.let { off[it] }?.let { return "This is switched off here: $it. Say so instead of explaining it." }
        return if (off.isEmpty()) page.text else "Switched off here, so leave it out of your explanation: ${off.values.joinToString("; ")}.\n\n${page.text}"
    }

    private fun isOn(key: String, courseId: UUID?): Boolean {
        computed.find { it.key == key }?.let { return it.value(courseId) != false }
        return settings.all.find { it.key == key }?.let { settings.get(it, courseId) } != false
    }

    companion object {
        /** What the manual explains and administrators or lecturers can switch off, by the key of the setting. */
        val SWITCHES = mapOf(
            "gamification.enabled" to "points and games (levels, quests, achievements, coins, items, leaderboards)",
            "gamification.xp.enabled" to "experience points and levels",
            "gamification.quests.enabled" to "daily quests",
            "gamification.achievements.enabled" to "achievements",
            "gamification.items.enabled" to "items, shop and inventory",
            "gamification.lottery.enabled" to "lottery",
            "gamification.leaderboards.enabled" to "leaderboards",
            "gamification.playerTypes.enabled" to "player types",
            "reward.enabled" to "the scores health, fitness, growth and power",
            "reward.scoreboard.enabled" to "scoreboard",
            "media.forum.enabled" to "forum",
            "media.forum.anonymous-posts" to "anonymous forum posts",
            "programming.available" to "programming exercises",
            "programming.ide.available" to "EduIDE, writing code in the browser",
            "assignment.uml.auto-evaluation" to "automatic grading of UML exercises",
            "course.self-enrollment.enabled" to "joining a course without being added",
            "content.stages.inOrder" to "stages that open one after the other",
            "content.repetition.enabled" to "contents that come back for repetition",
            "quiz.correction.show-solutions" to "solutions after a quiz",
            "ai.hints.available" to "hints from the AI",
            "ai.proactive-feedback.available" to "feedback from the tutor after a quiz or an exercise",
            "ai.code-feedback.enabled" to "the tutor reading the student's code",
            "ai.transcription.enabled" to "transcripts and captions made automatically",
        )

        /** Pages that are only about one of the [SWITCHES]. */
        val PAGE_SWITCHES = mapOf("gamification" to "gamification.enabled", "forum" to "media.forum.enabled", "programming" to "programming.available")

        private val FRONT_MATTER = Regex("\\A---\\R.*?\\R---\\R+", RegexOption.DOT_MATCHES_ALL)
        private val CODE = Regex("^```.*?^```$|`[^`\n]+`", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE))
        private val IMAGE = Regex("!\\[[^]]*]\\([^)]*\\)")
        private val TAG = Regex("</?[a-zA-Z][^>]*>|<!--.*?-->", RegexOption.DOT_MATCHES_ALL)
        private val CONTAINER = Regex("^:::(?: *\\w+ +(.+)|.*)$", RegexOption.MULTILINE)
        private val LINK = Regex("\\[([^]]+)]\\(([^)]+)\\)")
        private val BLANK_LINES = Regex("\\n(?:[ \\t]*\\n){2,}")

        /** Markdown for the documentation site as text for the model: without pictures, HTML and addresses within the site. Code stays as it is. */
        fun withoutSiteSyntax(page: String): String {
            val text = page.replace("\r\n", "\n").replace(FRONT_MATTER, "")
            var end = 0
            return buildString {
                for (code in CODE.findAll(text)) {
                    append(prose(text.substring(end, code.range.first))).append(code.value)
                    end = code.range.last + 1
                }
                append(prose(text.substring(end)))
            }.trim()
        }

        private fun prose(text: String) = text.replace(IMAGE, "").replace(TAG, "")
            .replace(CONTAINER) { match -> match.groupValues[1].let { if (it.isEmpty()) "" else "**$it**" } }
            .replace(LINK) { match ->
                val (label, target) = match.destructured
                val name = label.replace('\n', ' ')
                when {
                    target.startsWith("#") -> name
                    "://" in target -> "$name ($target)"
                    '/' in target -> "\"$name\" in the documentation"
                    else -> "$name (topic ${target.substringBefore(".md")})"
                }
            }
            .replace(BLANK_LINES, "\n\n")
    }
}
