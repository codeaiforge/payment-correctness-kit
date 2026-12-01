plugins { id("pck.library-conventions") }

description = "Fault model and commit-triggered fault injection"

dependencies {
    api(project(":pck-core"))
    api(platform(libs.testcontainers.bom))
    api(libs.testcontainers.toxiproxy)
}
