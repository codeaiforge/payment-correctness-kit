plugins { id("pck.library-conventions") }

description = "YAML-configured REST target adapter"

dependencies {
    api(project(":pck-core"))
    implementation(libs.jackson.yaml)
}
