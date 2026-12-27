pluginManagement {
    repositories {
        google { content { includeGroupByRegex("com\\.android.*|androidx.*|com\\.google.*") } }
        mavenCentral()
        gradlePluginPortal()
    }
}
dependencyResolutionManagement {
    repositoriesMode = RepositoriesMode.FAIL_ON_PROJECT_REPOS
    repositories {
        // Only AndroidX may come from Google Maven at runtime. com.android is build tooling.
        google { content { includeGroupByRegex("androidx.*|com\\.android.*") } }
        mavenCentral()
    }
}
rootProject.name = "offline-maps"
include(":app")
