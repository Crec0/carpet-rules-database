package dev.crec.generator

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import dev.crec.generator.config.Catalog
import dev.crec.generator.processor.parseJar
import dev.crec.generator.providers.CompatibilityIndex
import java.io.File

val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

fun main(args: Array<String>) {
    val keys =
        setOf(
            "--project",
            "--limit",
            "--output",
            "--config",
            "--resume",
            "--scans",
            "--report",
            "--scan-limit",
        )
    val options =
        args
            .filter { it.startsWith("-") && it != "--validate" }
            .associate {
                require('=' in it && it.substringBefore('=') in keys && it.substringAfter('=').isNotBlank()) {
                    "Invalid option $it"
                }
                it.substringBefore('=') to it.substringAfter('=')
            }
    val config = options["--config"] ?: "../data/repos.toml"
    val catalog = Catalog.load(config)
    if ("--validate" in args) {
        println("$config contains ${catalog.size} valid projects")
        return
    }
    val projects = catalog.filter {
        options["--project"] == null || options["--project"] in listOf(it.projectId, it.repo)
    }
    val local = args.filterNot { it.startsWith("-") }.map(::File)
    require(projects.isNotEmpty() && (local.isEmpty() || projects.size == 1)) {
        "Select one configured project with --project=ID for local jars"
    }
    val limit = options["--limit"]?.toInt()?.also { require(it > 0) } ?: 5
    val scanLimit = options["--scan-limit"]?.toInt()?.also { require(it >= 0) } ?: limit
    val output =
        File(options["--output"] ?: if (local.isEmpty()) "../data/parsed_data.json" else "build/local.json")
    val database = RuleDatabase()
    if (local.isNotEmpty()) {
        val project = projects.single()
        for (file in local) {
            val parsed = parseJar(project, file)
            check(parsed.rules.isNotEmpty()) { "No rules in $file" }
            val publication = Publication(emptyList(), null, parsed.version.orEmpty())
            for (rule in parsed.rules) database.add(project.repo, rule, publication)
        }
    } else {
        val resume = options["--resume"]?.let(::File) ?: output.takeIf { it.exists() }
        if (resume != null) database.restore(resume)
        val index =
            CompatibilityIndex(options["--scans"]?.let(::File) ?: File(output.parentFile, "scans.json"))
        val report =
            VersionReport(options["--report"]?.let(::File) ?: File(output.parentFile, "versions.json"))
        val base = catalog.firstOrNull { it.isBaseMod && it !in projects }
        val scanner = ReleaseScanner(database, index, report, limit, scanLimit, base)
        var failures = 0
        for (project in projects) {
            try {
                scanner.scan(project)
            } catch (e: Exception) {
                failures++
                System.err.println("::warning::${project.repo} - ${e.message}")
            }
        }
        index.save()
        report.save()
        if (failures > 0) {
            if (failures < projects.size || resume != null) database.save(output)
            error("$failures of ${projects.size} project scans failed")
        }
    }
    println(if (database.save(output)) "Updated $output" else "No changes to $output")
}
