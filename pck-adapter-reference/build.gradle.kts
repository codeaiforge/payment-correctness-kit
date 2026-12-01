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

// The image digests ship inside the jar, so a run uses exactly the images the repository pins.
tasks.processResources { from(rootDir) { include("versions.lock") } }
