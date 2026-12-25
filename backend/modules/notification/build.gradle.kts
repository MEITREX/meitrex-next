plugins { id("meitrex.module") }

dependencies {
    implementation("org.postgresql:postgresql") // LISTEN needs the driver's own API
}
