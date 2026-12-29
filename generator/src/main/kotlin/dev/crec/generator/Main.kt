package dev.crec.generator

import com.squareup.moshi.Moshi
import com.squareup.moshi.kotlin.reflect.KotlinJsonAdapterFactory
import dev.crec.generator.config.Catalog
import dev.crec.generator.config.PublicationSource
import dev.crec.generator.processor.parseJar
import dev.crec.generator.providers.CompatibilityIndex
import dev.crec.generator.providers.RequestLog
import java.io.File

val moshi: Moshi = Moshi.Builder().addLast(KotlinJsonAdapterFactory()).build()

private fun parseOptions(args: Array<String>): Map<String, String> {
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
    val options = mutableMapOf<String, String>()
    for (arg in args) {
        if (!arg.startsWith("-") || arg == "--validate") continue

        val key = arg.substringBefore('=')
        val value = arg.substringAfter('=', "")
        require(key in keys && value.isNotBlank()) { "Invalid option $arg" }
        options[key] = value
    }
    return options
}

fun main(args: Array<String>) {
    val initialTimeouts = RequestLog.timeoutCount
    try {
        runGenerator(args)
    } finally {
        println("[summary] HTTP timeouts=${RequestLog.timeoutCount - initialTimeouts}")
    }
}

private fun runGenerator(args: Array<String>) {
    val options = parseOptions(args)
    val config = options["--config"] ?: "../data/repos.toml"
    println("[catalog] Loading $config")
    val catalog = Catalog.load(config)
    if ("--validate" in args) {
        println("$config contains ${catalog.size} valid projects")
        return
    }
    val requested = options["--project"]
    val projects =
        catalog.filter { project ->
            requested == null || requested == project.projectId || requested == project.repo
        }
    println("[catalog] Selected ${projects.size} of ${catalog.size} projects")
    val local = args.filterNot { it.startsWith("-") }.map(::File)
    require(projects.isNotEmpty() && (local.isEmpty() || projects.size == 1)) {
        "Select one configured project with --project=ID for local jars"
    }
    val limit = options["--limit"]?.toInt() ?: 5
    require(limit > 0)
    val scanLimit = options["--scan-limit"]?.toInt() ?: limit
    require(scanLimit >= 0)

    val defaultOutput = if (local.isEmpty()) "../data/parsed_data.json" else "build/local.json"
    val output = File(options["--output"] ?: defaultOutput)
    val database = RuleDatabase()
    if (local.isNotEmpty()) {
        val project = projects.single()
        for (file in local) {
            println("[local] ${project.repo} parsing $file")
            val parsed = parseJar(project, file)
            println("[local] ${project.repo} / ${parsed.rules.size} rules")
            check(parsed.rules.isNotEmpty()) { "No rules in $file" }
            val publication = Publication(emptyList(), null, parsed.version.orEmpty())
            for (rule in parsed.rules) {
                database.add(project.repo, rule, publication)
            }
        }
    } else {
        val resume = options["--resume"]?.let(::File) ?: output.takeIf { it.exists() }
        if (resume != null) {
            println("[state] Restoring $resume")
            database.restore(resume)
        }
        val index =
            CompatibilityIndex(options["--scans"]?.let(::File) ?: File(output.parentFile, "scans.json"))
        val report =
            VersionReport(options["--report"]?.let(::File) ?: File(output.parentFile, "versions.json"))
        val base = catalog.firstOrNull { it.isBaseMod && it !in projects }
        val scanner = ReleaseScanner(database, index, report, limit, scanLimit, base)
        val modrinth = projects.filter { it.source == PublicationSource.MODRINTH }
        scanner.modrinth.prepare(modrinth.map { it.projectId })
        var failures = 0
        for ((position, project) in projects.withIndex()) {
            println("[project] ${position + 1}/${projects.size} ${project.repo}")
            try {
                scanner.scan(project)
            } catch (e: Exception) {
                failures++
                System.err.println("::warning::${project.repo} - ${e.message}")
            }
        }
        val repos = catalog.mapTo(hashSetOf()) { it.repo }
        val removed = database.retainRepositories(repos)
        if (removed > 0) println("[state] Removed rules for $removed projects outside the catalog")
        pruneCaches(repos, requested, failures, index, report)
        println("[state] Saving compatibility index and version report")
        index.save()
        report.save()
        if (failures > 0) {
            if (failures < projects.size || resume != null) {
                println("[state] Saving partial results to $output")
                database.save(output)
            }
            error("$failures of ${projects.size} project scans failed")
        }
    }
    println(if (database.save(output)) "[state] Updated $output" else "[state] No changes to $output")
}

internal fun pruneCaches(
    repos: Set<String>,
    requested: String?,
    failures: Int,
    index: CompatibilityIndex,
    report: VersionReport,
) {
    val scans = index.retainRepositories(repos, dropOwnerless = requested == null && failures == 0)
    val versions = report.retainRepositories(repos)
    if (scans > 0 || versions > 0) {
        println("[state] Pruned $scans cached scans and $versions version reports")
    }
}
