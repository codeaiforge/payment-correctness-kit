plugins { id("pck.library-conventions") }

description = "Target adapter for Apache Fineract"

dependencies {
    api(project(":pck-core"))
    implementation(project(":pck-oracle"))
    implementation(platform(libs.testcontainers.bom))
    implementation(libs.testcontainers.postgresql)
    implementation(libs.postgresql)
    implementation(libs.mariadb)
}
