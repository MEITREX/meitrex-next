package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.core.plainText
import java.text.Normalizer

/** Upper case runs, words that may begin with a capital, letters without case, numbers: `InvoiceItem` has two words. */
private val WORD = Regex("\\p{Lu}+(?!\\p{Ll})|\\p{Lu}?\\p{Ll}+|\\p{Lo}+|\\p{N}+")
private val ACCENTS = Regex("\\p{M}+")
private val CLASSIFIER = Regex("(?:class|interface|enum|package|component)\\s*\\(\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
private val ENTRIES = Regex("entries\\s*\\{([^}]*)}")
private val MEMBER = Regex("([\\p{L}_][\\p{L}\\p{N}_]*)\\s*[:(]")
private val IDENTIFIER = Regex("[\\p{L}_][\\p{L}\\p{N}_]*")

/** Says nothing about the solution, because every feedback on a diagram may contain it. */
private val EVERYDAY = setOf("name", "type", "value", "class", "attribute", "method", "association", "typ", "wert", "klasse", "attribut", "methode")

/**
 * Words that feedback needs whatever the solution is, but that are also names, above all of methods. They only count if the
 * feedback writes them as a name, see [writesAsName]. Words that point to something in the task, such as "price", do not belong here.
 */
private val ORDINARY = """
    add all any apply assign belong belongs both build calculate call can change check child children close compare complete compute connect contain
    contains correct count create data define delete describe detail details draw each edit element empty end error every example exclude execute
    extend field fill find first full get give group handle has have height id implement include index info information insert is item items keep key kind
    label last left length level line link list load look main make many match missing model more move need new next no note number object old on
    one only open or order other part parts pass place point points position previous print put read relate remove replace represent reset
    result return right role rule run same save search select send set show size solution sort start state step stop store sum task test text
    the think time to total true false try turn update use valid version view way width with work write
    alle alt andere anzeigen berechnen entfernen erste erstellen gleich hat hinzu hinzufügen holen ist kann laden letzte löschen neu nächste offen
    öffnen prüfen schließen setzen speichern suchen vergleichen zeigen ändern
""".words()

/** The same for words that German writes with a capital in every sentence, so the capital does not make them a name. */
private val ORDINARY_NOUNS = """
    anfang anzahl art aufgabe beispiel beschreibung beziehung daten ebene element ende ergebnis fehler gruppe größe information inhalt länge liste
    lösung menge nummer objekt position punkt punkte regel richtung rolle schritt seite start stelle summe teil text version zahl zeit zustand
""".words()

private const val QUOTES = "[\"'`„“”‚‘’«»*]"
private const val KIND = "class|interface|enum|enumeration|entity|Klasse|Schnittstelle|Aufzählung|Entität"
private const val CALLED = "called|named|namens|genannt|with the name|mit dem Namen|heißt"
private const val TYPE = "int|integer|float|double|string|boolean|bool|char|date|long|void|list"

private const val MIN_NAME_LENGTH = 3
private const val COPIED_WORDS = 6
private const val MAX_NAMES = 10

/**
 * Says what a feedback gives away of what the student must not see; null if nothing was found. Those are names of the
 * reference solution or in the grading rules (unless students may see the solution anyway) and longer pieces of both. What the
 * task or the student's own diagram contains is no secret. Unlike the model, this cannot be talked out of its finding, but it
 * does not notice a paraphrase.
 */
fun revealedBy(feedback: String, task: UmlEvaluationTask): String? {
    val said = Words(feedback)
    val known = Words("${plainText(task.taskDescription)}\n${task.studentSolution.diagramCode}\n${task.studentSolution.semanticModel.orEmpty()}")
    val reference = task.referenceSolution?.diagramCode?.takeUnless { task.showSolution }.orEmpty()

    val names = (names(reference) + namesInRules(task.gradingRules?.takeUnless { task.showSolution }.orEmpty())).distinct()
        .filter { (if (isOrdinary(it)) writesAsName(feedback, it) else said.mentions(it)) && !known.mentions(it) }
    if (names.isNotEmpty()) {
        val more = if (names.size > MAX_NAMES) " and ${names.size - MAX_NAMES} more" else ""
        return "It names parts of the solution that are neither in the task nor in the student's diagram: ${names.take(MAX_NAMES).joinToString()}$more."
    }
    val copied = said.runs() - known.runs()
    fun copiedFrom(text: String?) = Words(text.orEmpty()).runs().any { it in copied }
    if (copiedFrom(task.gradingRules)) return "It repeats a piece of the grading rules."
    if (copiedFrom(reference)) return "It repeats a piece of the solution."
    return null
}

/** Classes, attributes, methods and entries of enumerations. Labels are left out: "has" and "contains" are in every text. */
private fun names(code: String): List<String> {
    val members = code.split('\n', '{', '}').map { it.substringBefore('=') }.filter { '"' !in it }.flatMap { MEMBER.findAll(it) }.map { it.groupValues[1] }
    val entries = ENTRIES.findAll(code).flatMap { IDENTIFIER.findAll(it.groupValues[1]) }.map { it.value }
    return (CLASSIFIER.findAll(code).map { it.groupValues[1].trim() } + members + entries).distinct()
        .filter { it.length >= MIN_NAME_LENGTH && it.lowercase() !in EVERYDAY }.toList()
}

/** Names of classes and members in the rules, which are prose: only what is quoted or has a capital inside. */
private fun namesInRules(rules: String): List<String> =
    (Regex("$QUOTES([\\p{L}_][\\p{L}\\p{N}_]*)$QUOTES").findAll(rules).map { it.groupValues[1] } + Regex("\\p{L}*\\p{Ll}\\p{Lu}\\p{L}*").findAll(rules).map { it.value })
        .filter { it.length >= MIN_NAME_LENGTH && it.lowercase() !in EVERYDAY }.toList()

private fun isOrdinary(name: String) = name.words().all { it in ORDINARY || it in ORDINARY_NOUNS }

/**
 * Whether [text] contains an ordinary word as a name: in quotation marks, as `add()`, `size : int` or `addAll`, "a method named
 * add", "the class Order", or with a capital where an ordinary word has none.
 */
private fun writesAsName(text: String, name: String): Boolean {
    val escaped = Regex.escape(name)
    val word = "(?<![\\p{L}\\p{N}_])$escaped(?![\\p{L}\\p{N}_])"
    val patterns = listOf("$QUOTES$escaped(?:\\([^)]*\\))?$QUOTES", "$word\\(", "$word\\s*:\\s*(?:$TYPE)\\b", "(?:$CALLED)\\s+$word")
    val hasCapitalInside = name.drop(1).any { it.isUpperCase() || it == '_' }
    if (hasCapitalInside) return patterns.any { Regex(it, RegexOption.IGNORE_CASE).containsMatchIn(text) } || Regex(word).containsMatchIn(text)
    if (patterns.any { Regex(it, RegexOption.IGNORE_CASE).containsMatchIn(text) }) return true
    if (!name[0].isUpperCase()) return false
    if (Regex("(?:$KIND)\\s+$word|$word[ -](?:$KIND)").containsMatchIn(text)) return true
    return name.words().none { it in ORDINARY_NOUNS } && Regex("[\\p{L}\\p{N},;]\\s+$word").containsMatchIn(text)
}

/** Without accents, so that they do not hide a name. */
private fun String.words(): List<String> =
    WORD.findAll(Normalizer.normalize(this, Normalizer.Form.NFKD).replace(ACCENTS, "")).map { it.value.lowercase() }.toList()

private class Words(text: String) {
    private val words = text.words()

    /** However it is written: `InvoiceItem`, "invoice item", "Invoice-Items". */
    fun mentions(name: String): Boolean {
        val wanted = name.words().joinToString("")
        if (wanted.isEmpty()) return false
        return words.indices.any { start ->
            var end = start
            val found = StringBuilder()
            while (found.length < wanted.length && end < words.size) found.append(words[end++])
            found.startsWith(wanted) && found.length <= wanted.length + 2 // plural
        }
    }

    fun runs(): Set<String> = words.windowed(COPIED_WORDS) { it.joinToString(" ") }.toSet()
}
