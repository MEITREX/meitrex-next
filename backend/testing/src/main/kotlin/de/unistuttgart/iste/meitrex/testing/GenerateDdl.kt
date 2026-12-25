package de.unistuttgart.iste.meitrex.testing

import jakarta.persistence.Embeddable
import jakarta.persistence.Entity
import jakarta.persistence.MappedSuperclass
import org.hibernate.boot.MetadataSources
import org.hibernate.boot.registry.StandardServiceRegistryBuilder
import org.hibernate.boot.model.naming.PhysicalNamingStrategySnakeCaseImpl
import org.hibernate.tool.schema.spi.SchemaManagementToolCoordinator
import org.springframework.boot.hibernate.SpringImplicitNamingStrategy
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider
import org.springframework.core.type.filter.AnnotationTypeFilter
import java.io.File

/** Writes the DDL for all entities below a package to a file, without a database. Arguments: package, file. */
fun main(args: Array<String>) {
    val (basePackage, target) = args
    val scanner = object : ClassPathScanningCandidateComponentProvider(false) {
        override fun isCandidateComponent(definition: org.springframework.beans.factory.annotation.AnnotatedBeanDefinition) = true
    }
    listOf(Entity::class, MappedSuperclass::class, Embeddable::class).forEach { scanner.addIncludeFilter(AnnotationTypeFilter(it.java)) }
    val registry = StandardServiceRegistryBuilder()
        .applySetting("hibernate.dialect", "org.hibernate.dialect.PostgreSQLDialect")
        .applySetting("hibernate.boot.allow_jdbc_metadata_access", "false")
        .build()
    val sources = MetadataSources(registry)
    scanner.findCandidateComponents(basePackage).forEach { sources.addAnnotatedClassName(it.beanClassName) }
    val metadata = sources.metadataBuilder
        .applyImplicitNamingStrategy(SpringImplicitNamingStrategy())
        .applyPhysicalNamingStrategy(PhysicalNamingStrategySnakeCaseImpl())
        .build()
    File(target).apply { parentFile.mkdirs(); delete() }
    val settings = mapOf<String, Any>(
        "jakarta.persistence.schema-generation.scripts.action" to "create",
        "jakarta.persistence.schema-generation.scripts.create-target" to target,
        "hibernate.hbm2ddl.delimiter" to ";",
        "hibernate.format_sql" to "true",
    )
    SchemaManagementToolCoordinator.process(metadata, registry, settings) { }
    println("Wrote $target")
}
