plugins { id("meitrex.kotlin") }

dependencies {
    api(project(":platform"))
    api(project(":contracts"))
    api("org.springframework.boot:spring-boot-starter-test")
    api("org.springframework.boot:spring-boot-starter-graphql-test")
    api("org.springframework.boot:spring-boot-starter-data-jpa-test")
    api("org.springframework.boot:spring-boot-testcontainers")
    api("org.testcontainers:testcontainers-postgresql")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.modulith:spring-modulith-starter-jdbc")
    runtimeOnly("org.postgresql:postgresql")
}
