pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories {
        google(); mavenCentral()
        // Nur für die Texterkennung
        maven("https://jitpack.io") { content { includeGroupByRegex("cz\\.adaptech.*") } }
    }
}
rootProject.name = "app-template"
include(":app")
