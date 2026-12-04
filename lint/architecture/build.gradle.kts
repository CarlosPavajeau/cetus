// Rules about the code of every module and app that the compiler does not check. A failure names the rule and why.
plugins {
    id("cetus.java-conventions")
}

// The runtime classpath of each app that ships as a native binary, for NativeImageTest.
val nativeApps = listOf("api", "worker")
val nativeRuntimes = nativeApps.associateWith { app ->
    val scope = configurations.dependencyScope("${app}Runtime")
    configurations.resolvable("${app}RuntimeClasspath") {
        extendsFrom(scope.get())
        attributes {
            attribute(Usage.USAGE_ATTRIBUTE, objects.named(Usage.JAVA_RUNTIME))
            attribute(Category.CATEGORY_ATTRIBUTE, objects.named(Category.LIBRARY))
            attribute(LibraryElements.LIBRARY_ELEMENTS_ATTRIBUTE, objects.named(LibraryElements.JAR))
            attribute(Bundling.BUNDLING_ATTRIBUTE, objects.named(Bundling.EXTERNAL))
            attribute(TargetJvmEnvironment.TARGET_JVM_ENVIRONMENT_ATTRIBUTE, objects.named(TargetJvmEnvironment.STANDARD_JVM))
        }
    }
}

val projectsChecked = rootProject.subprojects
    .map { it.path }
    .filter { it.startsWith(":modules:") || it.startsWith(":apps:") }

dependencies {
    projectsChecked.forEach { testImplementation(project(it)) }
    nativeApps.forEach { add("${it}Runtime", project(":apps:$it")) }

    testImplementation(enforcedPlatform(libs.quarkus.bom))
    testImplementation(platform(libs.awssdk.bom))
    testImplementation(libs.microprofile.openapi.api)
    testImplementation(platform(libs.junit.bom))
    testImplementation(libs.archunit.junit5)
    testImplementation(libs.junit.jupiter)
    testImplementation(libs.assertj)
    testRuntimeOnly(libs.junit.launcher)
}

tasks.test {
    // The rule and its reason are in the failure message, which the default summary leaves out.
    testLogging {
        events("failed")
        exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
        showStackTraces = false
    }
    nativeRuntimes.forEach { (app, classpath) ->
        val properties = rootProject.file("apps/$app/src/main/resources/application.properties")
        inputs.files(classpath).withNormalizer(ClasspathNormalizer::class).withPropertyName("${app}Classpath")
        inputs.file(properties).withPathSensitivity(PathSensitivity.NONE).withPropertyName("${app}Properties")
        jvmArgumentProviders.add(CommandLineArgumentProvider {
            listOf("-Dcetus.$app.classpath=${classpath.get().asPath}", "-Dcetus.$app.properties=${properties.path}")
        })
    }
}
