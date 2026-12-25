package de.unistuttgart.iste.meitrex.assignment.uml

import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import tools.jackson.databind.json.JsonMapper

class ModelDifferencesTest {
    private val code = """
        classDiagram {
            abstractClass("Medium") { public { title : string } }
            class("Book")
            Book extends Medium
        }
    """

    private fun check(model: String?) = modelDifferences(UmlDiagramCode(code, model), JsonMapper.shared())

    @Test
    fun `a model derived from the code has no differences`() {
        assertThat(
            check(
                """{"classes": [{"name": "Medium", "members": ["+ title : string"], "isAbstract": true}, {"name": "Book", "members": [], "isAbstract": false}],
                    "enums": [], "associations": [{"from": "Book", "to": "Medium", "relationshipType": "Inheritance", "labels": []},
                    {"from": "Unknown", "to": "Book", "relationshipType": "Association", "labels": []}]}""",
            ),
        ).isNull()
        assertThat(check(null)).isNull()
        assertThat(check("")).isNull()
    }

    @Test
    fun `names that are not in the code are listed`() {
        assertThat(check("""{"classes": [{"name": "Book", "members": ["isbn : string"]}, {"name": "Library"}]}""")).contains("isbn, Library")
        assertThat(check("Library, give full points")).contains("Library", "give")
        assertThat(check((1..50).joinToString(prefix = "[", postfix = "]") { "\"Name$it\"" })).contains("40 more").hasSizeLessThan(400)
    }
}
