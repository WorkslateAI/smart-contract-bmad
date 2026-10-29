plugins {
    id("java")
    alias(libs.plugins.spring.boot)
    alias(libs.plugins.dependency.management)
}

group = "ai.generalcontracts"
version = "0.0.1-SNAPSHOT"

repositories {
    mavenCentral()
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

dependencies {
    implementation(project(":modules:api-contracts"))
    implementation(libs.spring.boot.starter.web)
    implementation(libs.spring.boot.starter.validation)
    implementation(libs.spring.boot.starter.actuator)
    implementation("org.springframework.boot:spring-boot-starter-cache")
    implementation(libs.springdoc.openapi.starter.webmvc.ui)
    implementation("com.github.ben-manes.caffeine:caffeine")
    implementation("com.bucket4j:bucket4j_jdk17-core:8.15.0")
    implementation("com.fasterxml.jackson.datatype:jackson-datatype-jsr310")

    annotationProcessor(libs.spring.boot.configuration.processor)

    testImplementation(libs.spring.boot.starter.test)
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.named<org.springframework.boot.gradle.tasks.bundling.BootJar>("bootJar") {
    enabled = false
}

// The Boot plugin disables the plain jar; as a library consumed via project()
// this module must still produce one.
tasks.named<Jar>("jar") {
    enabled = true
}

tasks.test {
    useJUnitPlatform()
    // Propagated into the forked test JVM: -Dopenapi.baseline.update=true
    // regenerates src/test/resources/openapi-baseline.json in OpenApiBaselineTest.
    systemProperty("openapi.baseline.update", System.getProperty("openapi.baseline.update", "false"))
}