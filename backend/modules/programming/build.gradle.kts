plugins { id("meitrex.module") }

dependencies {
    implementation("org.springframework.boot:spring-boot-starter-security")
    implementation("tools.jackson.module:jackson-module-kotlin")
    implementation("org.yaml:snakeyaml")
    implementation(libs.jgit)
    implementation(libs.jgit.http)
}
