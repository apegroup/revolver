plugins {
    alias(libs.plugins.kotlin.jvm)
    id("maven-publish")
}

val libBaseGroup: String by project
val libBaseVersion: String by project

group = libBaseGroup
version = libBaseVersion

kotlin {
    jvmToolchain(21)
}

dependencies {
    implementation(libs.ksp.api)
}

java {
    withSourcesJar()
}

publishing {
    publications {
        create<MavenPublication>("maven") {
            artifactId = "revolver-ksp"
            from(components["java"])
        }
    }
    repositories {
        maven {
            setUrl("https://maven.pkg.github.com/apegroup/revolver")
            name = "GitHubPackages"
            credentials {
                username = System.getenv("GH_USERNAME") ?: properties["GH_USERNAME"]?.toString()
                password = System.getenv("GH_TOKEN") ?: properties["GH_TOKEN"]?.toString()
            }
        }
    }
}
