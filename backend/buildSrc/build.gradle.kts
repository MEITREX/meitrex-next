plugins { `kotlin-dsl` }
repositories { gradlePluginPortal(); mavenCentral() }
dependencies {
    implementation(libs.kotlin.gradle)
    implementation(libs.kotlin.allopen)
    implementation(libs.kotlin.noarg)
    implementation(libs.boot.gradle)
}

// See meitrex.kotlin.gradle.kts: separate outputs for builds that run at the same time.
providers.gradleProperty("buildRoot").orNull?.let { layout.buildDirectory = file(it).resolve("buildSrc") }
