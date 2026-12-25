package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.platform.error.InvalidInputException
import org.jsoup.Jsoup
import org.jsoup.nodes.Document
import org.jsoup.safety.Cleaner
import org.jsoup.safety.Safelist

private const val MAX_LENGTH = 100_000
private val COMPACT = Document.OutputSettings().prettyPrint(false)

/** What the editor produces, as in forum posts, but without mentions. */
private val EDITOR_MARKUP = Safelist()
    .addTags(
        "p", "br", "hr", "strong", "b", "em", "i", "u", "s", "code", "pre", "blockquote", "ul", "ol", "li",
        "h1", "h2", "h3", "h4", "h5", "h6", "a",
    )
    .addAttributes("a", "href")
    .addProtocols("a", "href", "http", "https", "mailto")
    .addEnforcedAttribute("a", "rel", "noopener noreferrer nofollow")
    .addAttributes("ol", "start")

/** Leaves only simple formatting, because the text is shown to others as HTML. [what] names it in the message if it is too long. */
fun formattedText(html: String, what: String): String {
    if (html.length > MAX_LENGTH) throw InvalidInputException("The $what must not be longer than $MAX_LENGTH characters.")
    return Cleaner(EDITOR_MARKUP).clean(Jsoup.parseBodyFragment(html)).outputSettings(COMPACT).body().html()
}
