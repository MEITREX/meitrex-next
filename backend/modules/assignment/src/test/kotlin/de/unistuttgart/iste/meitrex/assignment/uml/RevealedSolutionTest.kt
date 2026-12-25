package de.unistuttgart.iste.meitrex.assignment.uml

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.util.UUID

class RevealedSolutionTest {
    private val reference = """
        classDiagram {
            class("Library") { public { name : string } }
            class("InvoiceItem") {
                public {
                    unitPrice : float
                    calculateTotal(discount : float) : float
                }
            } layout { pos = apos(400, 0) }
            enum("LoanState") { entries { OVERDUE
                RETURNED } }
            comment("Every item belongs to exactly one invoice of the library")
            Library -- InvoiceItem with { label("contains") }
        }
    """

    private fun check(feedback: String, diagram: String = "class(\"Book\")", showSolution: Boolean = false) = revealedBy(
        feedback,
        UmlEvaluationTask(
            UUID.randomUUID(), UUID.randomUUID(), "<p>Model a <b>library</b> that sells books.</p>", UmlDiagramCode(reference),
            "Missing class: two points. A wrong multiplicity costs one point.", 10, showSolution, UmlDiagramCode(diagram),
        ),
    )

    @Test
    fun `names of the solution are found however they are written`() {
        for (text in listOf("Add InvoiceItem.", "you need invoice items", "Es fehlen Invoice-Items", "What about the unit price?", "calculateTotal()", "It can be overdue", "loanstate")) {
            assertThat(check(text)).describedAs(text).contains("names parts of the solution")
        }
    }

    @Test
    fun `ordinary feedback passes`() {
        val text = "Good start! The class Library contains books, but its name has no type. Think about what is sold, and check the position and layout of the classes."
        assertThat(check(text)).isNull()
        assertThat(check("Your class InvoiceItem has no attributes.", diagram = "class(\"InvoiceItem\")")).isNull()
        assertThat(check("Add InvoiceItem.", showSolution = true)).isNull()
    }

    @Test
    fun `copied pieces of rules and solution are found`() {
        assertThat(check("The rules: a wrong multiplicity costs one point!", showSolution = true)).contains("grading rules")
        assertThat(check("Remember that every item belongs to exactly one thing.")).contains("piece of the solution")
    }
}
