plugins {
    id("pck.java-conventions")
    application
}

description = "The pck command-line runner"

application {
    mainClass = "com.codeaiforge.pck.runner.PckCommand"
    applicationName = "pck"
}

dependencies {
    implementation(project(":pck-core"))
    implementation(project(":pck-faults"))
    implementation(project(":pck-oracle"))
    implementation(project(":pck-scenarios"))
    implementation(project(":pck-report"))
    implementation(libs.picocli)
    runtimeOnly(libs.logback.classic)
    // Found by name through ServiceLoader (ADR-0009); never referenced at compile time.
    runtimeOnly(project(":pck-adapter-reference"))
    runtimeOnly(project(":pck-adapter-fineract"))
    runtimeOnly(project(":pck-adapter-generic-rest"))
    testImplementation(testFixtures(project(":pck-scenarios")))
}

// Run from the jar, so `pck --version` reads Implementation-Version from its manifest.
tasks.named<JavaExec>("run") { classpath = files(tasks.jar) + configurations.runtimeClasspath.get() }

testing {
    suites {
        named<JvmTestSuite>("integrationTest") {
            dependencies {
                implementation(libs.picocli)
                implementation(project(":pck-scenarios"))
            }
        }
    }
}
