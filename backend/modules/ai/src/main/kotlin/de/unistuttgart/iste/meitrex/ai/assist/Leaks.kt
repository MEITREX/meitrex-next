package de.unistuttgart.iste.meitrex.ai.assist

/* How a hint is searched for the solution. In doubt it counts as given away: another hint, or none, costs less. */

private val GAPS = Regex("[\\s\\-\u2010\u2011]+")
private val NUMBER = Regex("\\d[\\d.,]*")
private val SENTENCE_END = Regex("(?<=[.!?])\\s+|\n")

internal fun String.sentences(): List<String> = split(SENTENCE_END).map { it.trim() }.filter { it.isNotEmpty() }

/**
 * Whether [term] occurs as a word, also with an ending ("trees" for "tree") unless it is short. Up to three letters must be
 * spelled the same, or "No" would be found in every other sentence; abbreviations such as DFS are found in any case. With four
 * letters only the usual endings count, or "even" would be found in "event" and "real" in "really".
 */
internal fun String.mentions(term: String): Boolean {
    val wanted = term.replace(GAPS, " ").trim()
    if (wanted.isEmpty()) return false
    val end = when {
        wanted.length > 4 -> ""
        wanted.length == 4 -> "(?:e|en|er|ern|ed|es|ing|n|s)?(?![\\p{L}\\d])"
        else -> "(?![\\p{L}\\d])"
    }
    val options = if (wanted.length > 3 || wanted.length > 1 && wanted.none { it.isLowerCase() }) setOf(RegexOption.IGNORE_CASE) else emptySet()
    return Regex("(?<![\\p{L}\\d])${Regex.escape(wanted)}$end", options).containsMatchIn(replace(GAPS, " "))
}

/**
 * Whether the text names [option] as an answer. Options such as "always" or "true" are also ordinary words: they only count in
 * quotation marks or bold, or in a sentence that speaks about answers.
 */
internal fun String.namesOption(option: String): Boolean {
    val bare = option.trim().trimEnd('.', '!', '?', '…').trimEnd().ifEmpty { return option.isNotBlank() && option.trim() in this }
    if (bare.lowercase() !in ORDINARY) return mentions(bare)
    val word = Regex.escape(bare)
    if (Regex("[\"'„“”‚‘’»«*_`]$word[.,!]?[\"'“”‘’»«*_`]", RegexOption.IGNORE_CASE).containsMatchIn(this)) return true
    val asWord = Regex("(?<![\\p{L}\\d])$word(?![\\p{L}\\d])", RegexOption.IGNORE_CASE)
    return sentences().any { sentence -> asWord.containsMatchIn(sentence) && ABOUT_ANSWERS.containsMatchIn(asWord.replace(sentence, " ")) }
}

private val ORDINARY = """
    a about all always and any at before after both by can cannot can't each either equal equally every false few first for from greater
    has have he high higher in increases decreases is it larger last less low lower many maybe more most much neither never no none not
    nothing of often on one only or other out same second several she smaller some sometimes that the their them they third this those
    three to true two under unchanged up what which with without yes zero
    alle alles auch auf aus beide beides bei das dem den der die drei durch ein eine einem einen einer eins er erste es falsch für
    gleich größer häufig höher immer in ist ja jede jeder jedes kein keine keiner keines kleiner können man manchmal mehr mehrere mit
    nach nein nicht nichts nie niemals niedriger nur oder oft ohne selten sie sind stimmt stimmt nicht trifft zu trifft nicht zu und
    unverändert viele vielleicht von vor wahr weniger wenn wie zu zwei zweite
""".trim().split(Regex("\\s+")).toSet() + setOf("stimmt nicht", "trifft zu", "trifft nicht zu", "none of these", "all of these", "keine davon", "alle davon")
private val ABOUT_ANSWERS = Regex("(?<!\\p{L})(?:answer|option|choice|choose|pick|select|statement is|solution|correct|right|wrong|antwort|auswahl|wähl|lösung|aussage ist|richtig|korrekt|falsch)", RegexOption.IGNORE_CASE)

/** All numbers without their sign, those with separators in each possible reading: 1,024 may be 1024 or 1.024. */
internal fun String.numbers(): List<Double> = NUMBER.findAll(this).flatMap { match ->
    val text = match.value.trimEnd('.', ',')
    listOf(text, text.replace(',', '.'), text.replace(",", ""), text.replace(".", ""), text.replace(".", "").replace(',', '.')).distinct().mapNotNull { it.toDoubleOrNull() }
}.toList()
