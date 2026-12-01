pluginManagement { includeBuild("build-logic") }

dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories { mavenCentral() }
    // The catalog at gradle/libs.versions.toml is picked up as `libs` by convention.
}

rootProject.name = "payment-correctness-kit"

include(
    "pck-core",
    "pck-faults",
    "pck-oracle",
    "pck-scenarios",
    "pck-runner",
    "pck-report",
    "pck-adapter-reference",
    "pck-adapter-fineract",
    "pck-adapter-generic-rest",
    "pck-architecture-tests",
)
