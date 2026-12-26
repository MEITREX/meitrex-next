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
                    currency : string = "EUR"
                    add(item : Library) : void
                    size() : int
                    isOn() : boolean
                    Länge : int
                }
            } layout { pos = apos(400, 0) }
            enum("LoanState") { entries { OVERDUE
                RETURNED } }
            class("Order")
            class("Liste")
            class("Line (*")
            class("---")
            comment("Every item belongs to exactly one invoice of the library")
            Library -- InvoiceItem with { label("contains") }
        }
    """

    private fun check(feedback: String, diagram: String = "class(\"Book\")", showSolution: Boolean = false) = revealedBy(
        feedback,
        UmlEvaluationTask(
            UUID.randomUUID(), UUID.randomUUID(), "<p>Model a <b>library</b> that sells books.</p>", UmlDiagramCode(reference),
            "Missing class: two points. A wrong multiplicity costs one point. Without the TaxRate or a 'Voucher' one point less.", 10, showSolution, UmlDiagramCode(diagram),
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
    fun `ordinary words that are also names of the solution do not suppress feedback`() {
        val text = """
            Good work! Add the missing attributes, and in each class add their types. The size of the diagram is right. In order to improve it, think about
            what is on an invoice. Order the classes by topic. List all relations. For each method add a return type; its length (or size) does not matter.
            Die Liste der Attribute ist vollständig, aber die Länge der Namen ist sehr unterschiedlich. Füge die Zahl hinzu.
        """
        assertThat(check(text)).isNull()
    }

    @Test
    fun `ordinary words written as a name are found`() {
        for (text in listOf(
            "Write add().", "You need `size`.", "A method named add is missing.", "There is no size : int here.", "Es fehlt eine Methode namens add.", "isOn is missing.", "Use \"isOn\".",
            "There is no class Order.", "Every customer has an Order.", "The Order class is missing.", "Es fehlt die Klasse Liste.", "Give it 'Länge'.",
        )) {
            assertThat(check(text)).describedAs(text).contains("names parts of the solution")
        }
        assertThat(check("Write add().", diagram = "class(\"Book\") { public { add(x : int) : void } }")).isNull()
    }

    @Test
    fun `attributes with a value, names in the rules and disguised names are found`() {
        for (text in listOf("What about the currency?", "Think of the TaxRate.", "A voucher is missing.", "I-n-v-o-i-c-e-I-t-e-m", "Invo\u200biceItem", "Ínvöiceitem", "\uff29nvoiceItem")) {
            assertThat(check(text)).describedAs(text).contains("names parts of the solution")
        }
        assertThat(check("Think of the TaxRate.", showSolution = true)).isNull()
    }

    @Test
    fun `copied pieces of rules and solution are found`() {
        assertThat(check("The rules: a wrong multiplicity costs one point!", showSolution = true)).contains("grading rules")
        assertThat(check("Remember that every item belongs to exactly one thing.")).contains("piece of the solution")
    }
}
