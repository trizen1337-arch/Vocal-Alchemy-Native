pluginManagement {
    repositories { mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories {
        mavenCentral()
        // Not asked for the versions that don't need it.
        if (providers.gradleProperty("compose").orNull != "1.7.3") google { content { includeGroupByRegex("androidx\\..*") } }
    }
}
rootProject.name = "deivox-web-studio"
include(":ear")
