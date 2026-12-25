package dev.crec.generator

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.processor.SourceRules
import dev.crec.generator.processor.ValidatorLibraries
import dev.crec.generator.processor.parseRelease
import dev.crec.generator.processor.parseSourceArchive
import dev.crec.generator.providers.*

class ReleaseScanner(
    private val database: RuleDatabase,
    private val index: CompatibilityIndex,
    private val report: VersionReport,
    private val limit: Int,
    private val scanLimit: Int,
) {
    private val libraries = ValidatorLibraries()

    fun scan(project: CarpetExtension) =
        TemporaryJars().use { jars ->
            val published = project.releases().toList()
            if (published.isEmpty() && project.sourceFallback && !database.hasPublications(project.repo)) {
                val repository = GitRepository(project)
                val revision = repository.head()
                updateSource(project, revision) {
                    withSourceArchive(repository.archive(revision)) { file ->
                        parseSourceArchive(project, file, stableGames, libraries)
                    }
                }
                return@use
            }
            val assets = published.filter { it.isStable() }
            val candidates =
                if (project.source.gitHost) index.resolve(assets, scanLimit, stableGames, jars) else assets
            val selected = latest(candidates, stableGames)
            if (selected.isEmpty()) {
                report.unavailable(project.repo)
                println("${project.repo} has no compatible stable publications")
                return@use
            }
            update(project, selected, jars)
        }

    internal fun updateSource(project: CarpetExtension, revision: String, parse: () -> SourceRules) {
        val repo = project.repo
        val current = database.source(repo)
        val tree = GitRepository(project).tree(revision)
        if (current?.revision == revision && current.url == tree) {
            report.recordSource(repo, current)
            return
        }
        val parsed = parse()
        val source = SourceReference(tree, revision, parsed.minecraft)
        database.replaceSource(repo, source, parsed.rules)
        report.recordSource(repo, source)
        println("$repo / source ${revision.take(8)} / ${parsed.rules.size} rules")
    }

    internal fun update(project: CarpetExtension, selected: List<ReleaseAsset>, jars: TemporaryJars) {
        val repo = project.repo
        val scanned = mutableSetOf<ReleaseAsset>()
        val failures = mutableSetOf<ReleaseAsset>()
        database.refreshPublished(repo, selected)
        for (release in selected) {
            val needed = report.needsScan(repo, release, database)
            if (!needed) {
                if (project.isBaseMod) libraries.register(project, release)
                continue
            }
            if (scanned.size + failures.size >= limit) continue
            try {
                val file = jars.get(release)
                val parsed = parseRelease(project, release, file, libraries)
                if (project.isBaseMod) libraries.register(project, release, file)
                database.replace(repo, parsed)
                scanned += release
                println("$repo / ${release.version} / ${parsed.values.sumOf { it.size }} rules")
            } catch (e: Exception) {
                failures += release
                System.err.println("::warning::$repo / ${release.version} - ${e.message}")
            }
        }
        if (failures.isEmpty() && !project.source.gitHost) {
            database.retainGames(repo, selected.flatMapTo(hashSetOf()) { it.minecraft })
        }
        report.record(repo, selected, database, scanned, failures)
    }
}
