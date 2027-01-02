plugins {
    id("dev.kikugie.stonecutter")
}

// Node iterated against by default in the IDE / single-version Gradle tasks.
stonecutter active "26.4.1"

// Aggregate task so it is discoverable in the IDE Gradle panel and runnable as `./gradlew buildAll`.
tasks.register("buildAll") {
    group = "build"
    description = "Builds (compile + mixins + remap) every supported Minecraft version."
    dependsOn(subprojects.map { "${it.path}:build" })
}
