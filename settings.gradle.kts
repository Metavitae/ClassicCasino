pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "ClassicCasino"
include(":game")
// Dress Lab (app/) is parked by the founder, Nov 16: kept in the repo, not built. Add ":app" back to build it.
