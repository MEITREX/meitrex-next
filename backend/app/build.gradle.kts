plugins {
    id("meitrex.kotlin")
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":platform"))
    rootProject.subprojects.filter { it.path.startsWith(":modules:") }.forEach { implementation(project(it.path)) }
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    testImplementation(project(":testing"))
    testImplementation(libs.archunit)
}

tasks.bootJar { archiveFileName = "meitrex.jar" }

// compared with the code by SettingsReferenceTest
tasks.test { inputs.files(rootProject.file("../docs/reference/settings.json")) }
