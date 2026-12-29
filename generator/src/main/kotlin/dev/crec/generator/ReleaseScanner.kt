package dev.crec.generator

import dev.crec.generator.config.CarpetExtension
import dev.crec.generator.processor.SourceRules
import dev.crec.generator.processor.ValidatorLibraries
import dev.crec.generator.processor.parseRelease
import dev.crec.generator.processor.parseSourceArchive
import dev.crec.generator.providers.CompatibilityIndex
import dev.crec.generator.providers.GitRepository
import dev.crec.generator.providers.ModrinthBatch
import dev.crec.generator.providers.ReleaseAsset
import dev.crec.generator.providers.TemporaryJars
import dev.crec.generator.providers.latest
import dev.crec.generator.providers.releases
import dev.crec.generator.providers.stableGames
import dev.crec.generator.providers.withSourceArchive

class ReleaseScanner(
    private val database: RuleDatabase,
    private val index: CompatibilityIndex,
    private val report: VersionReport,
    private val limit: Int,
    private val scanLimit: Int,
    private val dependency: CarpetExtension? = null,
) {
    internal val modrinth = ModrinthBatch()
    private val libraries by lazy {
        val result = ValidatorLibraries()
        if (dependency != null) {
            TemporaryJars().use { jars ->
                val selected = select(dependency, dependency.releases(modrinth).toList(), jars)
                for (release in selected) {
                    result.register(dependency, release)
                }
            }
        }
        result
    }

    private fun select(
        project: CarpetExtension,
        published: List<ReleaseAsset>,
        jars: TemporaryJars,
    ): List<ReleaseAsset> {
        val candidates =
            if (project.source.gitHost) {
                index.resolve(project.repo, published, scanLimit, stableGames, jars)
            } else {
                published
            }
        val selected = latest(candidates, stableGames)
        println("[releases] ${project.repo} selected ${selected.size} of ${published.size} publications")
        return selected
    }

    fun scan(project: CarpetExtension) =
        TemporaryJars().use { jars ->
            println("[releases] Listing ${project.repo}")
            val published = project.releases(modrinth).toList()
            if (published.isEmpty() && project.sourceFallback && !database.hasPublications(project.repo)) {
                println("[source] ${project.repo} checking fallback revision")
                val repository = GitRepository(project)
                val revision = repository.head()
                updateSource(project, revision) {
                    withSourceArchive(repository.archive(revision)) { file ->
                        parseSourceArchive(project, file, stableGames, libraries)
                    }
                }
                return@use
            }
            val selected = select(project, published, jars)
            if (selected.isEmpty()) {
                report.unavailable(project.repo)
                println("[releases] ${project.repo} has no compatible stable publications")
                return@use
            }
            update(project, selected, jars)
        }

    internal fun updateSource(
        project: CarpetExtension,
        revision: String,
        parse: () -> SourceRules,
    ) {
        val repo = project.repo
        val current = database.source(repo)
        val tree = GitRepository(project).tree(revision)
        if (current?.revision == revision && current.url == tree) {
            println("[source] $repo skipping unchanged ${revision.take(8)}")
            report.recordSource(repo, current)
            return
        }
        println("[source] $repo fetching and parsing ${revision.take(8)}")
        val parsed = parse()
        val source = SourceReference(tree, revision, parsed.minecraft)
        database.replaceSource(repo, source, parsed.rules)
        report.recordSource(repo, source)
        println("[source] $repo / source ${revision.take(8)} / ${parsed.rules.size} rules")
    }

    internal fun update(
        project: CarpetExtension,
        selected: List<ReleaseAsset>,
        jars: TemporaryJars,
    ) {
        val repo = project.repo
        val scanned = mutableSetOf<ReleaseAsset>()
        val failures = mutableSetOf<ReleaseAsset>()
        val (pending, known) = selected.partition { report.needsScan(repo, it, database) }
        val deferred = (pending.size - limit).coerceAtLeast(0)
        println("[releases] $repo skipping ${known.size} known, $deferred deferred by limit")
        database.refreshPublished(repo, known)
        if (project.isBaseMod) {
            for (release in selected) {
                libraries.register(project, release)
            }
        }

        for (release in pending.take(limit)) {
            try {
                val file = jars.get(release)
                println("[jar] $repo parsing ${release.version}")
                val parsed = parseRelease(project, release, file, libraries)
                val covered = parsed.keys.flatMap { it.minecraft }
                val missing = release.minecraft.filter { it !in covered && database.hasGame(repo, it) }
                check(missing.isEmpty()) { "No replacement rules for $missing" }
                if (project.isBaseMod) {
                    libraries.register(project, release, file)
                }
                database.replace(repo, parsed)
                scanned += release
                println("[jar] $repo / ${release.version} / ${parsed.values.sumOf { it.size }} rules")
            } catch (e: Exception) {
                failures += release
                System.err.println("::warning::$repo / ${release.version} - ${e.message}")
            }
        }
        if (failures.isEmpty() && !project.source.gitHost) {
            database.retainGames(repo, selected.flatMapTo(hashSetOf()) { it.minecraft })
        }
        report.record(repo, selected, database, scanned, failures)
        check(failures.isEmpty()) { "${failures.size} release scans failed" }
    }
}
