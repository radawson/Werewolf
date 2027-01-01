plugins {
    id("org.gradle.toolchains.foojay-resolver-convention") version ("1.0.0")
}

gradle.extra["projectName"] = "Werewolf"
rootProject.name = gradle.extra["projectName"].toString().lowercase()

// Include the shared Clockworx data library as a composite build.
// Local development uses a sibling checkout; CI and fresh clones fetch it when missing.
val clockworxDataDir = file("../clockworx-data")
if (!clockworxDataDir.resolve("settings.gradle.kts").isFile) {
    if (clockworxDataDir.exists()) {
        throw GradleException(
            "Expected a clockworx-data checkout at ${clockworxDataDir.absolutePath}, " +
                "but that path exists and is not a Gradle project."
        )
    }
    logger.lifecycle(
        "clockworx-data not found at ${clockworxDataDir.absolutePath}; " +
            "cloning https://github.com/radawson/clockworx-data.git"
    )
    val clone = ProcessBuilder(
        "git",
        "clone",
        "--depth",
        "1",
        "https://github.com/radawson/clockworx-data.git",
        clockworxDataDir.absolutePath
    ).inheritIO().start()
    val exit = clone.waitFor()
    if (exit != 0) {
        throw GradleException("Failed to clone clockworx-data (exit $exit).")
    }
}

includeBuild("../clockworx-data") {
    dependencySubstitution {
        substitute(module("org.clockworx:clockworx-data")).using(project(":"))
    }
}
