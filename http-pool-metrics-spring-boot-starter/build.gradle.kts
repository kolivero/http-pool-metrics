plugins {
    `java-library`
    `maven-publish`
    alias(libs.plugins.spotless)
}

description = "Per-host connection pool metrics for Apache HttpClient 5 in Spring Boot applications."

// CI passes -PspringBootVersion to test against newer Boot lines than the one we build with.
val springBootBom =
    providers.gradleProperty("springBootVersion")
        .orElse(libs.versions.spring.boot)
        .map { "org.springframework.boot:spring-boot-dependencies:$it" }

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(platform(springBootBom.get()))
    implementation(libs.spring.boot.autoconfigure)
    implementation(libs.spring.boot.http.client)
    implementation(libs.micrometer.core)

    annotationProcessor(platform(springBootBom.get()))
    annotationProcessor(libs.spring.boot.configuration.processor)

    // Optional for applications: present only if they bring it.
    compileOnly(libs.httpclient5)

    testImplementation(libs.httpclient5)
    testImplementation(libs.spring.boot.restclient)
    testImplementation(libs.spring.boot.micrometer.metrics)

    testImplementation(libs.spring.boot.starter.test)
    testRuntimeOnly(libs.junit.platform.launcher)
}

publishing {
    publications {
        create<MavenPublication>("starter") {
            from(components["java"])
        }
    }
}

tasks.withType<JavaCompile>().configureEach {
    options.encoding = "UTF-8"
    // Annotation processors warn about annotations they do not claim. That is expected, so skip it.
    options.compilerArgs.addAll(listOf("-parameters", "-Xlint:all", "-Xlint:-processing", "-Werror"))
}

tasks.withType<Test>().configureEach {
    useJUnitPlatform()
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
    }
}

spotless {
    java {
        target("src/**/*.java")
        googleJavaFormat(libs.versions.google.java.format.get())
    }
}
