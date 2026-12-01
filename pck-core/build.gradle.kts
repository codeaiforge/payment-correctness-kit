plugins { id("pck.library-conventions") }

description = "Domain model, target adapter contract, seeds and statistics"
dependencies { api(libs.slf4j.api) }

// The image digests ship inside the core jar, so every module runs exactly the images the repository pins.
tasks.processResources { from(rootDir) { include("versions.lock") } }
