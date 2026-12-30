// Plugins are declared here once so that all modules load the same copy of each.
plugins {
    alias(libs.plugins.spotless) apply false
    alias(libs.plugins.spring.boot) apply false
}
