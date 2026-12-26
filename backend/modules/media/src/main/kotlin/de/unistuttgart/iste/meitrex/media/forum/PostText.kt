package de.unistuttgart.iste.meitrex.media.forum

import de.unistuttgart.iste.meitrex.contracts.event.DELETED_USER
import de.unistuttgart.iste.meitrex.media.MediaSettings
import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import de.unistuttgart.iste.meitrex.platform.settings.SettingsService
import java.text.Normalizer
import java.util.UUID
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.nodes.Element
import org.jsoup.nodes.TextNode
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist
import org.springframework.stereotype.Component

/** Turns what users write into what we store: only the markup our editor produces, and no swear words. */
@Component
class PostText(private val settings: SettingsService) {
    private val filter = ProfanityFilter.fromResources("/profanity/de.txt", "/profanity/en.txt")

    fun title(raw: String, courseId: UUID): String {
        val title = raw.trim()
        if (title.isEmpty()) throw InvalidInputException("The title must not be empty.")
        if (title.length > 255) throw InvalidInputException("The title must not be longer than 255 characters.")
        return if (filters(courseId)) filter.censor(title) else title
    }

    fun content(html: String, courseId: UUID): String {
        if (html.length > MAX_LENGTH) throw InvalidInputException("The post must not be longer than $MAX_LENGTH characters.")
        val body = Cleaner(EDITOR_MARKUP).clean(Jsoup.parseBodyFragment(html)).outputSettings(COMPACT).body()
        if (body.text().isBlank()) throw InvalidInputException("The post must not be empty.")
        body.select("[class]").forEach { element ->
            val allowed = element.classNames().filter { if (element.normalName() == "span") it == "mention" else it.startsWith("language-") }
            if (allowed.isEmpty()) element.removeAttr("class") else element.attr("class", allowed.joinToString(" "))
        }
        val limit = settings.get(MediaSettings.MAX_MENTIONS, courseId)
        if (body.mentions().size > limit) throw InvalidInputException("A post can mention at most $limit people.", "LIMIT_REACHED")
        if (filters(courseId)) body.forEachNode { if (it is TextNode) it.text(filter.censor(it.wholeText)) }
        return body.html()
    }

    private fun filters(courseId: UUID) = settings.get(MediaSettings.PROFANITY_FILTER, courseId)

    private companion object {
        const val MAX_LENGTH = 100_000

        /** TipTap's starter kit, underline and mentions. */
        val EDITOR_MARKUP: Safelist = Safelist()
            .addTags(
                "p", "br", "hr", "strong", "b", "em", "i", "u", "s", "code", "pre", "blockquote", "ul", "ol", "li",
                "h1", "h2", "h3", "h4", "h5", "h6", "a", "span",
            )
            .addAttributes("a", "href")
            .addProtocols("a", "href", "http", "https", "mailto")
            .addEnforcedAttribute("a", "rel", "noopener noreferrer nofollow")
            .addAttributes("ol", "start")
            .addAttributes("code", "class")
            .addAttributes("span", "class", "data-type", "data-id", "data-label", "data-mention-suggestion-char")
    }
}

private val COMPACT: Document.OutputSettings = Document.OutputSettings().prettyPrint(false)

private fun Element.mentions(): Set<UUID> = select("span[data-id]").mapNotNull {
    try {
        UUID.fromString(it.attr("data-id").trim())
    } catch (_: IllegalArgumentException) {
        null // mentions nobody
    }
}.toSet()

fun mentionedIn(html: String): Set<UUID> = Jsoup.parseBodyFragment(html).body().mentions()

/** Takes the name of the user out of stored [html] where others mention them, and their id wherever it is. */
fun withoutMentions(html: String, userId: UUID): String {
    return renameMentions(html, userId, "deleted").replace(userId.toString(), DELETED_USER.toString(), ignoreCase = true)
}

/** Shows [name] where the user is mentioned. */
fun renameMentions(html: String, userId: UUID, name: String): String {
    val body = Jsoup.parseBodyFragment(html).outputSettings(COMPACT).body()
    body.select("span[data-id]").filter { it.attr("data-id").trim().equals(userId.toString(), ignoreCase = true) }.forEach {
        if (it.hasAttr("data-label")) it.attr("data-label", name)
        it.text("@$name")
    }
    return body.html()
}

/** Finds words and phrases also if they are written with accents, repeated letters or look-alike characters. */
class ProfanityFilter(phrases: Collection<String>) {
    private val phrases = phrases.map(::wordsOf).filter { words -> words.sumOf { it.length } >= 3 }.toSet()

    /** To compare with stretched words, of which nobody knows whether they had one or two of the letter. */
    private val shortened = this.phrases.map { it.map(::shorten) }.filter { words -> words.sumOf { it.length } >= 3 }.toSet()
    private val longest = this.phrases.maxOfOrNull { it.size } ?: 0

    fun censor(text: String): String {
        val tokens = WORD.findAll(text).toList()
        val words = tokens.map { normalize(it.value) }
        // only from three letters on: "rapping" is no swear word
        val stretched = tokens.map { REPETITION.containsMatchIn(it.value.lowercase()) }
        val result = StringBuilder(text)
        for (start in words.indices) {
            val length = (minOf(longest, words.size - start) downTo 1).find { length ->
                val candidate = words.subList(start, start + length)
                candidate in phrases || stretched.subList(start, start + length).any { it } && candidate.map(::shorten) in shortened
            } ?: continue
            tokens.subList(start, start + length).flatMap { it.range }.forEach { result.setCharAt(it, '*') }
        }
        return result.toString()
    }

    private fun wordsOf(text: String) = WORD.findAll(text).map { normalize(it.value) }.toList()

    /** Three or more of a letter become two. */
    private fun normalize(word: String) = Normalizer.normalize(word, Normalizer.Form.NFD).replace(ACCENTS, "").lowercase()
        .replace('0', 'o').replace('1', 'i').replace('@', 'a').replace('$', 's')
        .replace(REPETITION, "$1$1")

    private fun shorten(word: String) = word.replace(DOUBLE, "$1")

    companion object {
        private val WORD = Regex("[\\p{L}\\p{M}\\p{N}@$]+")
        private val ACCENTS = Regex("\\p{M}+")
        private val REPETITION = Regex("(.)\\1{2,}")
        private val DOUBLE = Regex("(.)\\1+")

        fun fromResources(vararg paths: String) = ProfanityFilter(
            paths.flatMap { path -> ProfanityFilter::class.java.getResourceAsStream(path)!!.bufferedReader().readLines() }
                .map { it.removePrefix("\uFEFF").trim() }
                .filter { it.isNotEmpty() && !it.startsWith("#") },
        )
    }
}
