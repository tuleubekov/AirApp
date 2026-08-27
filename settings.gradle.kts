pluginManagement {
    repositories {
        google {
            content {
                includeGroupByRegex("com\\.android.*")
                includeGroupByRegex("com\\.google.*")
                includeGroupByRegex("androidx.*")
            }
        }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google()
        mavenCentral()
    }
}

rootProject.name = "AirApp"
include(":app")
include(":core")
include(":feature:day-1-chat")
include(":feature:day-2-format")
include(":feature:day-3-reasoning")
include(":feature:day-4-temperature")
include(":feature:day-5-models")
include(":feature:day-6-agent")
include(":feature:day-7-memory")
include(":feature:day-8-tokens")
include(":feature:day-9-context")
include(":feature:day-10-strategies")
include(":feature:day-11-memory")
include(":feature:day-12-personalization")
include(":feature:day-13-stateful")
include(":feature:day-14-invariants")
include(":feature:day-15-transitions")
