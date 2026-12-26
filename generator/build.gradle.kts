import groovy.json.JsonSlurper
import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    id("com.gradleup.shadow") version "9.6.1"
    id("org.jlleitschuh.gradle.ktlint") version "15.0.1"
    application
}

group = "dev.crec"

version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { content { includeGroup("net.fabricmc") } }
}

application {
    mainClass.set("dev.crec.generator.MainKt")
}

ktlint {
    version.set("1.8.0")
}

kotlin {
    jvmToolchain(26)

    compilerOptions {
        jvmTarget.set(JvmTarget.JVM_26)
        extraWarnings.set(true)
    }
}

dependencies {
    implementation("net.fabricmc:fabric-loader:0.16.14") { isTransitive = false }
    implementation("org.yaml:snakeyaml:2.4")
    testImplementation(kotlin("test"))
    implementation(platform(kotlin("bom")))

    implementation("com.squareup.moshi:moshi-kotlin:1.15.2")

    implementation(platform("com.squareup.okhttp3:okhttp-bom:5.5.1"))
    implementation("com.squareup.okhttp3:okhttp")

    implementation("org.tomlj:tomlj:1.1.1")
}

tasks.processResources {
    val site = JsonSlurper().parse(file("../data/site.json")) as Map<*, *>
    val repository = site["repository"] as String
    inputs.property("repository", repository)
    filesMatching("user-agent.txt") {
        expand("repository" to repository)
    }
}

tasks.shadowJar {
    archiveFileName.set("generator.jar")
    mergeServiceFiles()
}
