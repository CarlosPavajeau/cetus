rootProject.name = "build-logic"

pluginManagement {
    repositories {
        // Google's Maven Central mirror first: Maven Central answers GitHub runners with 429, and Gradle fails on it
        // instead of trying the next repository. mavenCentral() stays as the fallback for anything the mirror lacks.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        gradlePluginPortal()
    }
}

dependencyResolutionManagement {
    repositories {
        // Google's Maven Central mirror first: Maven Central answers GitHub runners with 429, and Gradle fails on it
        // instead of trying the next repository. mavenCentral() stays as the fallback for anything the mirror lacks.
        maven("https://maven-central.storage-download.googleapis.com/maven2/") { name = "MavenCentralMirror" }
        gradlePluginPortal()
        mavenCentral()
    }
    versionCatalogs {
        create("libs") {
            from(files("../gradle/libs.versions.toml"))
        }
    }
}
