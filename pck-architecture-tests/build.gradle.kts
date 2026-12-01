plugins { id("pck.java-conventions") }

description = "Architecture rules (not published)"

dependencies {
    testImplementation(libs.archunit)
    listOf(
        ":pck-core",
        ":pck-faults",
        ":pck-oracle",
        ":pck-scenarios",
        ":pck-runner",
        ":pck-report",
        ":pck-adapter-reference",
        ":pck-adapter-fineract",
        ":pck-adapter-generic-rest",
    ).forEach { testImplementation(project(it)) }
}
