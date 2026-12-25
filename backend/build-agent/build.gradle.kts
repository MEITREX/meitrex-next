plugins {
    id("meitrex.kotlin")
    id("org.springframework.boot")
}

dependencies {
    implementation(project(":contracts")) // the protocol with the application
    implementation("org.springframework.boot:spring-boot-starter")
    implementation("org.springframework.boot:spring-boot-starter-restclient")
    implementation("org.springframework.boot:spring-boot-starter-webmvc") // only for health and metrics
    implementation("org.springframework.boot:spring-boot-starter-actuator")
    implementation("tools.jackson.module:jackson-module-kotlin")
    runtimeOnly("io.micrometer:micrometer-registry-prometheus")
    implementation(libs.docker.java)
    implementation(libs.docker.java.transport)
    implementation(libs.kubernetes.client)

    // The end-to-end test starts the real programming module.
    testImplementation(project(":modules:programming"))
    testImplementation(project(":platform"))
    testImplementation(project(":schema"))
    testImplementation(project(":testing"))
    testImplementation(libs.springmockk)
    testImplementation(libs.jgit)
    testImplementation("io.fabric8:kubernetes-server-mock:${libs.versions.kubernetes.get()}")
}

tasks.bootJar { archiveFileName = "build-agent.jar" }
