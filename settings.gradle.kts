pluginManagement {
    includeBuild("build-logic")
    repositories {
        // Google's Maven Central mirror first: Maven Central answers GitHub runners with 429, and Gradle fails on it
        // instead of trying the next repository. mavenCentral() stays as the fallback for anything the mirror lacks.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        gradlePluginPortal()
        mavenCentral()
    }
}

dependencyResolutionManagement {
    repositories {
        // Google's Maven Central mirror first: Maven Central answers GitHub runners with 429, and Gradle fails on it
        // instead of trying the next repository. mavenCentral() stays as the fallback for anything the mirror lacks.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        mavenCentral()
    }
}

rootProject.name = "cetus"

include(
    "modules:domain",
    "modules:persistence",
    "modules:jobs",
    "modules:ubl",
    "modules:signing",
    "modules:dian-client",
    "modules:aws",
    "modules:email",
    "modules:webhooks",
    "modules:notifications",
    "modules:cache",
    "modules:payments",
    "modules:credits",
    "apps:api",
    "apps:worker",
    "apps:dian-mock",
    "lint:architecture",
    "lint:errorprone",
    "lint:telemetry",
)
