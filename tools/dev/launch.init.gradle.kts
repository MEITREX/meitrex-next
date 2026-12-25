// For ./dev: writes down how to start a Spring Boot application without Gradle, which makes it easy to stop and restart.
val target = File(System.getenv("MEITREX_DEV_LAUNCH"))

allprojects {
    if (name != "app" && name != "build-agent") return@allprojects
    afterEvaluate {
        val classpath = the<SourceSetContainer>()["main"].runtimeClasspath
        val launcher = the<JavaToolchainService>().launcherFor(the<JavaPluginExtension>().toolchain)
        val file = target.resolve("$name.txt")
        tasks.register("describeLaunch") {
            inputs.files(classpath)
            doLast {
                file.parentFile.mkdirs()
                file.writeText((listOf(launcher.get().executablePath.asFile) + classpath.files.filter { it.exists() }).joinToString("\n"))
            }
        }
    }
}
