plugins { id("pck.library-conventions") }

description = "Target adapter for the reference payment service"

dependencies {
    api(project(":pck-core"))
    implementation(project(":pck-oracle"))
    implementation(platform(libs.testcontainers.bom))
    implementation(libs.testcontainers.postgresql)
    implementation(libs.testcontainers.kafka)
    implementation(libs.postgresql)
}

// The lost-response fault is proven against this target here; adapters never use pck-faults in main code.
testing {
    suites {
        named<JvmTestSuite>("integrationTest") { dependencies { implementation(project(":pck-faults")) } }
    }
}
