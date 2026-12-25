plugins { id("org.gradle.toolchains.foojay-resolver-convention") version "1.0.0" }

rootProject.name = "meitrex"

include("schema", "contracts", "platform", "testing", "app", "build-agent")

val modules = listOf(
    "user", "course", "content", "media", "quiz", "flashcard", "assignment", "programming",
    "skilllevel", "reward", "gamification", "notification", "ai",
)
modules.forEach {
    include("modules:$it")
}
