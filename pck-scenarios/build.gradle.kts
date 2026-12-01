plugins { id("pck.library-conventions") }

description = "Scenario catalogue and controls"

dependencies {
    api(project(":pck-core"))
    api(project(":pck-faults"))
}
