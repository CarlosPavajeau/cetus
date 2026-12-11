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
    implementation(project(":modules:aws"))
    implementation(project(":modules:cache"))
    // Only to verify the signature of Resend's delivery webhooks; the API never sends email.
    implementation(project(":modules:email"))
    // Only to validate uploaded certificates; the API never signs nor calls the DIAN.
    implementation(project(":modules:signing"))
    // Only to sign checkouts and verify Wompi's events; the worker asks Wompi for the transactions.
    implementation(project(":modules:payments"))
    implementation(project(":modules:credits"))

    implementation(libs.quarkus.arc)
    implementation(libs.quarkus.rest)
    implementation(libs.quarkus.rest.jackson)
    implementation(libs.quarkus.hibernate.validator)
    implementation(libs.quarkus.flyway)
    implementation(libs.flyway.postgresql)
    implementation(libs.quarkus.smallrye.jwt)
    implementation(libs.quarkus.smallrye.openapi)
    implementation(libs.quarkus.smallrye.health)
    implementation(libs.quarkus.logging.json)
    implementation(libs.quarkus.micrometer.opentelemetry)
    // Valkey, shared by the replicas for the rate limits (SharedRateLimiter).
    implementation(libs.quarkus.redis.client)

    testImplementation(libs.quarkus.junit)
    testImplementation(project(":lint:telemetry"))
    testImplementation(libs.quarkus.smallrye.jwt.build)
    testImplementation(libs.rest.assured)
    testImplementation(libs.assertj)
    testImplementation(libs.testcontainers)

    nativeTestImplementation(libs.testcontainers.postgresql)
    nativeTestImplementation(libs.testcontainers.localstack)
}

// The native suite brings its own Postgres (NativeStack); the test profile's Dev Services would replace its URL.
tasks.named<Test>("testNative") {
    systemProperty("%test.quarkus.datasource.devservices.enabled", "false")
}
