plugins { id("pck.library-conventions") }

description = "YAML-configured REST target adapter"

dependencies {
    api(project(":pck-core"))
    implementation(project(":pck-oracle"))
    implementation(libs.jackson.yaml)
    implementation(libs.slf4j.api)
    implementation(libs.postgresql)
    implementation(libs.mariadb)
}
