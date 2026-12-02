plugins {
    id("java")
}

group = "ai.generalcontracts"
version = "1.0.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    // Apache Velocity template engine (Jakarta EE compatible; replaces deprecated spring-boot-starter-velocity)
    implementation("org.apache.velocity:velocity-engine-core:2.4.1")

    // JExcelAPI for reading legacy .xls workbooks (jxl.Workbook/WorkbookSettings)
    implementation("net.sourceforge.jexcelapi:jxl:2.6.12")

    testImplementation(platform("org.junit:junit-bom:6.1.3"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

tasks.test {
    useJUnitPlatform()
}