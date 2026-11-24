pluginManagement {
    repositories { google(); mavenCentral(); gradlePluginPortal() }
}
dependencyResolutionManagement {
    repositories { google(); mavenCentral() }
}
rootProject.name = "ClassicCasino"
include(":game")
// Kithe Link: copied from ~/LinkLab (never edited there), with the table lock (Seal) and QR-code rooms added
include(":kithe-link")
// Dress Lab (app/) is parked by the founder, Nov 16: kept in the repo, not built. Add ":app" back to build it.
