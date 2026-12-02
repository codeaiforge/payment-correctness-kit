plugins { id("pck.library-conventions") }

description = "Read-only JDBC ledger oracle"

dependencies {
    api(project(":pck-core"))
    runtimeOnly(libs.postgresql)
    runtimeOnly(libs.mariadb)
}

testing {
    suites {
        named<JvmTestSuite>("integrationTest") {
            dependencies {
                implementation(libs.testcontainers.postgresql)
                implementation(libs.postgresql)
                implementation(libs.testcontainers.mariadb)
                implementation(libs.mariadb)
            }
        }
    }
}
