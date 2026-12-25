plugins { id("meitrex.module") }

dependencies {
    implementation(libs.openai)
}

// The tutor explains MEITREX with the pages for students, see tutor/Help.kt.
tasks.processResources {
    val pages = rootProject.layout.projectDirectory.dir("../docs/guide/student").asFileTree.matching { include("*.md") }
    from(pages) { into("ai/help") }
    doFirst { check(!pages.isEmpty) { "docs/guide/student is missing. An image needs it as the build context \"student-guide\", see Dockerfile." } }
}

// Help.kt names settings of other modules.
tasks.test { inputs.files(rootProject.file("../docs/reference/settings.json")) }

// The stand-in for a model gateway that the tests use, as a server: ./gradlew :modules:ai:fakeOpenAi -Pport=4000
tasks.register<JavaExec>("fakeOpenAi") {
    group = "application"
    classpath = project.the<SourceSetContainer>()["test"].runtimeClasspath
    mainClass = "de.unistuttgart.iste.meitrex.ai.fake.FakeOpenAiServerKt"
    args(providers.gradleProperty("port").getOrElse("4000"))
}
