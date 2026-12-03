plugins {
    java
    `jvm-test-suite`
    id("com.diffplug.spotless")
}

val libs = the<VersionCatalogsExtension>().named("libs")

fun lib(alias: String) = libs.findLibrary(alias).get()

fun ver(alias: String) = libs.findVersion(alias).get().requiredVersion

group = "com.codeaiforge"
version = "1.0.0-SNAPSHOT"

java { toolchain { languageVersion = JavaLanguageVersion.of(21) } }

tasks.withType<JavaCompile>().configureEach {
    options.release = 21
    options.compilerArgs.addAll(listOf("-Xlint:all", "-Werror", "-parameters"))
}

testing {
    suites {
        val test by getting(JvmTestSuite::class) {
            useJUnitJupiter(ver("junit"))
            dependencies { implementation(lib("assertj")) }
        }
        // Testcontainers suites; each class carries @Testcontainers(disabledWithoutDocker = true),
        // so without Docker they are reported as skipped, not failed.
        register<JvmTestSuite>("integrationTest") {
            useJUnitJupiter(ver("junit"))
            dependencies {
                implementation(project())
                implementation(lib("assertj"))
                implementation(platform(lib("testcontainers-bom")))
                implementation(lib("testcontainers-junit"))
            }
            targets.all { testTask.configure { shouldRunAfter(test) } }
        }
    }
}

tasks.named("check") { dependsOn(testing.suites.named("integrationTest")) }

spotless {
    java {
        palantirJavaFormat(ver("palantir-java-format"))
        removeUnusedImports()
        trimTrailingWhitespace()
        endWithNewline()
        licenseHeader(
            """
            /*
             * Copyright 2026 CodeAIForge
             * SPDX-License-Identifier: Apache-2.0
             */
            """.trimIndent()
        )
    }
}

tasks.named<Jar>("jar") {
    manifest {
        attributes(
            "Implementation-Title" to project.name,
            "Implementation-Version" to project.version,
            "Implementation-Vendor" to "CodeAIForge",
        )
    }
}

tasks.withType<Jar>().configureEach {
    from(rootDir) {
        include("LICENSE", "NOTICE")
        into("META-INF")
    }
}
