plugins {
    id("pck.java-conventions")
    `java-library`
    `maven-publish`
}

java {
    withJavadocJar()
    withSourcesJar()
}

tasks.named<Javadoc>("javadoc") {
    // Contracts are stated on the types; per-member comments for records and @return-only getters add noise.
    // Every other doclint group (broken references, HTML, syntax) stays on.
    (options as StandardJavadocDocletOptions).addStringOption("Xdoclint:all,-missing", "-quiet")
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            from(components["java"])
            pom {
                name = project.name
                description = provider { project.description }
                url = "https://github.com/codeaiforge/payment-correctness-kit"
                licenses {
                    license {
                        name = "Apache-2.0"
                        url = "https://www.apache.org/licenses/LICENSE-2.0"
                    }
                }
                developers {
                    developer {
                        name = "Dimitris Sofianos"
                        organization = "CodeAIForge"
                        organizationUrl = "https://www.codeaiforge.com/"
                    }
                }
                scm {
                    url = "https://github.com/codeaiforge/payment-correctness-kit"
                    connection = "scm:git:https://github.com/codeaiforge/payment-correctness-kit.git"
                    developerConnection = "scm:git:ssh://git@github.com/codeaiforge/payment-correctness-kit.git"
                }
            }
        }
    }
    // No remote repository yet: publishToMavenLocal only.
}
