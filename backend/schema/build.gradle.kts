plugins {
    id("meitrex.kotlin")
    alias(libs.plugins.dgs.codegen)
}

dependencies {
    api(platform(libs.boot.bom))
    api("com.fasterxml.jackson.core:jackson-annotations")
}

tasks.generateJava {
    schemaPaths = mutableListOf("$projectDir/src/main/resources/graphql")
    language = "KOTLIN"
    packageName = "de.unistuttgart.iste.meitrex.generated"
    subPackageNameTypes = "dto"
    generateClient = false
    generateDataTypes = true
    typeMapping = mutableMapOf(
        "DateTime" to "java.time.OffsetDateTime",
        "Date" to "java.time.LocalDate",
        "Time" to "java.time.OffsetTime",
        "LocalTime" to "java.time.LocalTime",
        "UUID" to "java.util.UUID",
        "Url" to "java.net.URL",
        "JSON" to "kotlin.Any",
    )
}

// The code generator rewrites every file. Compiling only the changed ones loses classes (Kotlin 2.4, DGS codegen 8.9).
tasks.compileKotlin {
    incremental = false
    outputs.cacheIf { false } // older cache entries may lack classes
}
