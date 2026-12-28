pluginManagement {
    repositories { gradlePluginPortal(); mavenCentral(); google {
            content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.android.*"); includeGroupByRegex("com\\.google\\.(android|testing).*") }
        } }
}
dependencyResolutionManagement {
    repositories { mavenCentral(); google {
            content { includeGroupByRegex("androidx.*"); includeGroupByRegex("com\\.android.*"); includeGroupByRegex("com\\.google\\.(android|testing|ai).*") }
        } }
}
rootProject.name = "maison"
include(":socle", ":app")
