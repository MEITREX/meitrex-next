package de.unistuttgart.iste.meitrex

import com.tngtech.archunit.core.importer.ClassFileImporter
import com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses
import com.tngtech.archunit.library.dependencies.SlicesRuleDefinition.slices
import org.junit.jupiter.api.Test

class ModuleBoundariesTest {
    private val root = "de.unistuttgart.iste.meitrex"
    private val shared = setOf("contracts", "platform", "generated", "testing")

    /** ImportOption.DoNotIncludeTests would only work if the output folder is called "build". */
    private val classes = ClassFileImporter().withImportOption { !it.contains("/classes/kotlin/test/") }.importPackages(root)
    private val modules = classes.map { it.packageName }.filter { it.startsWith("$root.") }
        .map { it.removePrefix("$root.").substringBefore('.') }.toSet() - shared

    @Test
    fun `modules know each other only through contracts`() {
        modules.forEach { module ->
            val others = (modules - module).map { "$root.$it.." }.toTypedArray()
            noClasses().that().resideInAPackage("$root.$module..").should().dependOnClassesThat().resideInAnyPackage(*others).check(classes)
        }
    }

    @Test
    fun `the platform does not know the modules`() {
        noClasses().that().resideInAnyPackage("$root.platform..", "$root.contracts..")
            .should().dependOnClassesThat().resideInAnyPackage(*modules.map { "$root.$it.." }.toTypedArray()).check(classes)
    }

    @Test
    fun `packages within the platform have no cycles`() {
        slices().matching("$root.platform.(*)..").should().beFreeOfCycles().check(classes)
    }
}
