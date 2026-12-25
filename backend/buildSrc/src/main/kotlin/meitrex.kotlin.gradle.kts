// Base conventions for every Kotlin project in the build.
plugins {
    id("org.jetbrains.kotlin.jvm")
    id("org.jetbrains.kotlin.plugin.spring")
    id("org.jetbrains.kotlin.plugin.jpa")
    id("org.jetbrains.kotlin.plugin.allopen")
}

val libs = the<VersionCatalogsExtension>().named("libs")
fun lib(name: String) = libs.findLibrary(name).get()

group = "de.unistuttgart.iste.meitrex"
version = providers.gradleProperty("releaseVersion").getOrElse("0.0.0-dev")

// Lets several checkouts or agents build the same tree at once without sharing outputs.
providers.gradleProperty("buildRoot").orNull?.let { root ->
    layout.buildDirectory = file(root).resolve(path.removePrefix(":").replace(':', '/').ifEmpty { "root" })
}

repositories { mavenCentral() }

kotlin {
    jvmToolchain(25)
    compilerOptions { freeCompilerArgs.addAll("-Xjsr305=strict", "-Xannotation-default-target=param-property") }
}

allOpen {
    annotation("jakarta.persistence.Entity")
    annotation("jakarta.persistence.MappedSuperclass")
    annotation("jakarta.persistence.Embeddable")
}

dependencies {
    "implementation"(platform(lib("boot-bom")))
    "implementation"(platform(lib("modulith-bom")))
    "implementation"("org.jetbrains.kotlin:kotlin-reflect")
    "testImplementation"("org.springframework.boot:spring-boot-starter-test")
    "testImplementation"(lib("mockk"))
    "testRuntimeOnly"("org.junit.platform:junit-platform-launcher")
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    maxHeapSize = "1g"
    systemProperty("spring.test.context.cache.maxSize", "4")
}
