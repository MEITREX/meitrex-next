// A feature module of the core application. Modules see each other only through :contracts.
plugins { id("meitrex.kotlin") }

val libs = the<VersionCatalogsExtension>().named("libs")

dependencies {
    "implementation"(project(":schema"))
    "implementation"(project(":contracts"))
    "implementation"(project(":platform"))
    "implementation"("org.springframework.boot:spring-boot-starter-graphql")
    "implementation"("org.springframework.boot:spring-boot-starter-webmvc")
    "implementation"("org.springframework.boot:spring-boot-starter-data-jpa")
    "implementation"("org.springframework.boot:spring-boot-starter-validation")
    "implementation"("org.springframework.modulith:spring-modulith-events-api")
    "testImplementation"(project(":testing"))
    "testImplementation"(libs.findLibrary("springmockk").get())
}

// Prints the DDL Hibernate expects for this module, as the starting point of a Flyway migration.
tasks.register<JavaExec>("generateDdl") {
    group = "persistence"
    val module = project.name
    val target = layout.buildDirectory.file("ddl/$module.sql")
    classpath = the<SourceSetContainer>()["test"].runtimeClasspath
    mainClass = "de.unistuttgart.iste.meitrex.testing.GenerateDdlKt"
    args("de.unistuttgart.iste.meitrex.$module", target.get().asFile.path)
    outputs.file(target)
}
