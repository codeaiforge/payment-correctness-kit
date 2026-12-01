plugins {
    id("pck.library-conventions")
    `java-test-fixtures`
}

description = "Scenario catalogue and controls"

dependencies {
    api(project(":pck-core"))
    api(project(":pck-faults"))
}

// The in-memory target is shared with pck-runner's tests; it is never published.
val javaComponent = components["java"] as AdhocComponentWithVariants
listOf("testFixturesApiElements", "testFixturesRuntimeElements").forEach {
    javaComponent.withVariantsFromConfiguration(configurations[it]) { skip() }
}
