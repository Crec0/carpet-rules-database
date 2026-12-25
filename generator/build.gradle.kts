import org.jetbrains.kotlin.gradle.dsl.JvmTarget

plugins {
    kotlin("jvm") version "2.4.21"
    id("com.gradleup.shadow") version "9.6.1"
    application
}

group = "dev.crec"

version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
    maven("https://maven.fabricmc.net/") { content { includeGroup("net.fabricmc") } }
}

application {
    applicationName = "generator"
    mainClass.set("dev.crec.generator.MainKt")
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

    val moshiVersion = "1.15.2"
    implementation("com.squareup.moshi:moshi-kotlin:$moshiVersion")

    implementation(platform("com.squareup.okhttp3:okhttp-bom:5.5.1"))
    implementation("com.squareup.okhttp3:okhttp")

    implementation("org.tomlj:tomlj:1.1.1")
}

tasks.shadowJar {
    archiveFileName.set("generator.jar")
    mergeServiceFiles()
}
