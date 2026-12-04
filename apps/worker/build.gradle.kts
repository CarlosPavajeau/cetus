plugins {
    id("cetus.java-conventions")
    id("io.quarkus")
}

dependencies {
    implementation(enforcedPlatform(libs.quarkus.bom))
    implementation(platform(libs.awssdk.bom))

    implementation(project(":modules:domain"))
    implementation(project(":modules:persistence"))
    implementation(project(":modules:jobs"))
    implementation(project(":modules:webhooks"))
    implementation(project(":modules:notifications"))
    implementation(project(":modules:ubl"))
    implementation(project(":modules:signing"))
    implementation(project(":modules:dian-client"))
    implementation(project(":modules:aws"))
    implementation(project(":modules:email"))
    implementation(project(":modules:cache"))
    implementation(project(":modules:payments"))
    implementation(project(":modules:credits"))

    implementation(libs.quarkus.arc)
    implementation(libs.quarkus.scheduler)
    implementation(libs.quarkus.smallrye.health)
    implementation(libs.quarkus.logging.json)
    implementation(libs.quarkus.micrometer.opentelemetry)
    // Graphic representation (PDF) and its QR code.
    implementation(libs.openpdf)
    // OpenPDF draws with java.awt (colors, fonts); in the native image AWT needs this extension.
    implementation(libs.quarkus.awt)
    implementation(libs.zxing.core)
    // GraalVM substitutions for the native image (FopGlyphSubstitutions).
    compileOnly(libs.graalvm.nativeimage)
    // Webhook deliveries: its pluggable DNS checks the very addresses it connects to (DNS rebinding).
    implementation(libs.okhttp)
    // OkHttp is written in Kotlin; overrides of its interfaces repeat its nullness annotations.
    compileOnly(libs.jetbrains.annotations)

    testImplementation(libs.quarkus.junit)
    testImplementation(project(":lint:telemetry"))
    // The worker never migrates in production; tests create the schema the same way the API does.
    testImplementation(libs.quarkus.flyway)
    testImplementation(libs.flyway.postgresql)
    testImplementation(libs.assertj)
    testImplementation(libs.opentelemetry.sdk.testing)

    nativeTestImplementation(libs.rest.assured)
    nativeTestImplementation(libs.testcontainers.postgresql)
    nativeTestImplementation(libs.testcontainers.localstack)
    // The worker never migrates: NativeStack creates the schema, and starts the DIAN mock in its JVM.
    nativeTestImplementation(libs.flyway.core)
    nativeTestImplementation(libs.flyway.postgresql)
    nativeTestImplementation(project(":apps:dian-mock"))
}

// The native suite brings its own Postgres (NativeStack); the test profile's Dev Services would replace its URL.
tasks.named<Test>("testNative") {
    systemProperty("%test.quarkus.datasource.devservices.enabled", "false")
}
