rootProject.name = "http-pool-metrics"

dependencyResolutionManagement {
    repositories {
        mavenCentral()
    }
}

include("http-pool-metrics-spring-boot-starter")

// Sample apps. Never published, and the starter must not depend on them.
include("demo:caller", "demo:downstream")
