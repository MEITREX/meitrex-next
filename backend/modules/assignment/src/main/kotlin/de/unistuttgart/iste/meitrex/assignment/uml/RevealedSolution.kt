package de.unistuttgart.iste.meitrex.assignment.uml

import de.unistuttgart.iste.meitrex.assignment.core.plainText

/** Upper case runs, words that may begin with a capital, letters without case, numbers: `InvoiceItem` has two words. */
private val WORD = Regex("\\p{Lu}+(?!\\p{Ll})|\\p{Lu}?\\p{Ll}+|\\p{Lo}+|\\p{N}+")
private val CLASSIFIER = Regex("(?:class|interface|enum|package|component)\\s*\\(\\s*\"([^\"]*)\"", RegexOption.IGNORE_CASE)
private val ENTRIES = Regex("entries\\s*\\{([^}]*)}")
private val MEMBER = Regex("([\\p{L}_][\\p{L}\\p{N}_]*)\\s*[:(]")
private val IDENTIFIER = Regex("[\\p{L}_][\\p{L}\\p{N}_]*")

/** Says nothing about the solution, because every feedback on a diagram may contain it. */
private val EVERYDAY = setOf("name", "type", "value", "class", "attribute", "method", "association", "typ", "wert", "klasse", "attribut", "methode")
private const val MIN_NAME_LENGTH = 3
private const val COPIED_WORDS = 6
private const val MAX_NAMES = 10

/**
 * Says what a feedback gives away of what the student must not see; null if nothing was found. Those are names of the
 * reference solution (unless students may see it anyway) and longer pieces of it or of the grading rules. What the task or
 * the student's own diagram contains is no secret. Unlike the model, this cannot be talked out of its finding, but it does
 * not notice a paraphrase.
 */
fun revealedBy(feedback: String, task: UmlEvaluationTask): String? {
    val said = Words(feedback)
    val known = Words("${plainText(task.taskDescription)}\n${task.studentSolution.diagramCode}\n${task.studentSolution.semanticModel.orEmpty()}")
    val reference = task.referenceSolution?.diagramCode?.takeUnless { task.showSolution }.orEmpty()

    val names = names(reference).filter { said.mentions(it) && !known.mentions(it) }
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
    val members = code.split('\n', '{', '}').filter { '"' !in it && '=' !in it }.flatMap { MEMBER.findAll(it) }.map { it.groupValues[1] }
    val entries = ENTRIES.findAll(code).flatMap { IDENTIFIER.findAll(it.groupValues[1]) }.map { it.value }
    return (CLASSIFIER.findAll(code).map { it.groupValues[1].trim() } + members + entries).distinct()
        .filter { it.length >= MIN_NAME_LENGTH && it.lowercase() !in EVERYDAY }.toList()
}

private class Words(text: String) {
    private val words = WORD.findAll(text).map { it.value.lowercase() }.toList()

    /** However it is written: `InvoiceItem`, "invoice item", "Invoice-Items". */
    fun mentions(name: String): Boolean {
        val wanted = Words(name).words.joinToString("")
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
