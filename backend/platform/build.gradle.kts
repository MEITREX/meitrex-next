plugins { id("meitrex.kotlin") }

dependencies {
    api(project(":schema"))
    api(project(":contracts"))
    api("org.springframework.boot:spring-boot-starter-graphql")
    api("org.springframework.boot:spring-boot-starter-webmvc")
    api("org.springframework.boot:spring-boot-starter-websocket")
    api("org.springframework.boot:spring-boot-starter-data-jpa")
    api("org.springframework.boot:spring-boot-starter-validation")
    api("tools.jackson.module:jackson-module-kotlin") // without it, stored events cannot be read back into data classes
    api("org.springframework.boot:spring-boot-starter-security-oauth2-resource-server")
    implementation("org.springframework.boot:spring-boot-starter-flyway")
    implementation("org.springframework.modulith:spring-modulith-starter-jdbc")
    implementation("org.flywaydb:flyway-database-postgresql")
    implementation(libs.extended.scalars)
    implementation(libs.extended.validation)
    implementation(platform(libs.aws.bom))
    implementation(libs.aws.s3)
    implementation(libs.aws.http)
    runtimeOnly("org.postgresql:postgresql")
    testImplementation(project(":testing"))
    testImplementation(libs.springmockk)
    testImplementation("org.springframework.modulith:spring-modulith-events-core")
}
