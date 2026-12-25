package de.unistuttgart.iste.meitrex

import org.springframework.boot.autoconfigure.SpringBootApplication
import org.springframework.boot.runApplication
import org.springframework.context.annotation.FullyQualifiedAnnotationBeanNameGenerator

/** Beans are named after their full class name, so two modules may both have a class called `Maintenance`. */
@SpringBootApplication(nameGenerator = FullyQualifiedAnnotationBeanNameGenerator::class)
class MeitrexApplication

fun main(args: Array<String>) {
    runApplication<MeitrexApplication>(*args)
}
