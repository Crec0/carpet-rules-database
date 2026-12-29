package dev.crec.generator

import dev.crec.generator.processor.Rule
import dev.crec.generator.processor.RuleTranslation
import dev.crec.generator.processor.ruleType
import dev.crec.generator.providers.ReleaseAsset
import okio.buffer
import okio.source
import java.io.File
import java.nio.file.Files
import java.nio.file.StandardCopyOption

data class Publication(
    val minecraft: List<String>,
    val url: String?,
    val version: String,
    val published: String? = null,
    @Transient val translations: List<RuleTranslation> = emptyList(),
)

data class SourceReference(
    val url: String,
    val revision: String,
    val minecraft: List<String>,
)

fun ReleaseAsset.publication() = Publication(minecraft, publicationUrl, version, published.ifBlank { null })

/** Write to a temporary file so a failed write leaves the previous result intact. */
fun File.writeIfChanged(text: String): Boolean {
    val target = absoluteFile
    target.parentFile.mkdirs()
    val temp = File.createTempFile("generator-", ".tmp", target.parentFile)
    try {
        temp.writeText(text)
        if (target.exists() && Files.mismatch(temp.toPath(), target.toPath()) == -1L) return false
        Files.move(temp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING)
        return true
    } finally {
        temp.delete()
    }
}

class RuleDatabase {
    private val projects = linkedMapOf<String, MutableMap<Rule, MutableSet<Publication>>>()
    private val sources = mutableMapOf<String, SourceReference>()
    private val sourceAdapter = moshi.adapter(SourceReference::class.java)
    private val ruleAdapter = moshi.adapter(Rule::class.java).serializeNulls()
    private val publicationAdapter = moshi.adapter(Publication::class.java)
    private val json = moshi.adapter(Any::class.java).serializeNulls()
    private var original: File? = null
    private var modified = false

    fun source(repo: String) = sources[repo]

    fun hasPublications(repo: String) = repo in projects && repo !in sources

    fun retainRepositories(repos: Set<String>): Int {
        val before = projects.size
        if (projects.keys.retainAll(repos)) {
            sources.keys.retainAll(repos)
            modified = true
        }
        return before - projects.size
    }

    fun replaceSource(
        repo: String,
        reference: SourceReference,
        rules: List<Rule>,
    ) {
        require(!hasPublications(repo)) { "Cannot overwrite published rules with source results" }
        require(rules.isNotEmpty()) { "No Java rules found in $repo" }
        sources[repo] = reference
        projects[repo] =
            rules.associateTo(linkedMapOf()) { it.copy(type = ruleType(it.type)) to linkedSetOf() }
        modified = true
    }

    fun add(
        repo: String,
        rule: Rule,
        publication: Publication,
    ) {
        val rows = projects.getOrPut(repo) { linkedMapOf() }
        val key = rule.copy(type = ruleType(rule.type), translations = emptyList())
        val link =
            if (rule.translations.isEmpty()) {
                publication
            } else {
                val compatible =
                    rule.translations.filter { text ->
                        text.minecraft.isEmpty() || text.minecraft.any { it in publication.minecraft }
                    }
                publication.copy(translations = compatible)
            }
        val links = rows.getOrPut(key) { linkedSetOf() }
        if (links.add(link)) {
            modified = true
        }
    }

    fun hasGame(
        repo: String,
        game: String,
        asset: ReleaseAsset? = null,
    ) = projects[repo]?.values.orEmpty().any { links ->
        links.any { link ->
            val matchesAsset =
                asset == null ||
                    (link.url == asset.publicationUrl && link.version == asset.version)
            game in link.minecraft && matchesAsset
        }
    }

    fun has(
        repo: String,
        asset: ReleaseAsset,
    ) = asset.minecraft.all { hasGame(repo, it, asset) }

    /** Refresh metadata for known artifacts without opening the jar again. */
    fun refreshPublished(
        repo: String,
        assets: List<ReleaseAsset>,
    ) {
        val dates =
            assets
                .filter { it.published.isNotBlank() }
                .associate { (it.publicationUrl to it.version) to it.published }
        for (links in projects[repo]?.values.orEmpty()) {
            val updates =
                links.mapNotNull { link ->
                    val date = dates[link.url to link.version] ?: return@mapNotNull null
                    if (date == link.published) null else link to link.copy(published = date)
                }
            if (updates.isEmpty()) continue
            for ((old, updated) in updates) {
                links.remove(old)
                links.add(updated)
            }
            modified = true
        }
    }

    /** Remove unsupported Minecraft versions only after a complete, nonempty release listing. */
    fun retainGames(
        repo: String,
        supported: Set<String>,
    ) {
        val rows = projects[repo] ?: return
        if (supported.isEmpty()) return
        val iterator = rows.iterator()
        while (iterator.hasNext()) {
            val publications = iterator.next().value
            val changed = publications.filter { release -> release.minecraft.any { it !in supported } }
            if (changed.isEmpty()) continue
            modified = true
            for (publication in changed) {
                publications.remove(publication)
                val keep = publication.minecraft.filter { it in supported }
                if (keep.isNotEmpty()) {
                    publications.add(publication.copy(minecraft = keep))
                }
            }
            if (publications.isEmpty()) {
                iterator.remove()
            }
        }
        if (rows.isEmpty()) {
            projects.remove(repo)
        }
    }

    /** Replace all rules for each affected Minecraft version so deleted rules disappear. */
    fun replace(
        repo: String,
        parsed: Map<ReleaseAsset, List<Rule>>,
    ) {
        val updates = parsed.filterValues { it.isNotEmpty() }
        if (updates.isEmpty()) return
        sources.remove(repo)
        val games = updates.keys.flatMapTo(hashSetOf()) { it.minecraft }
        val old = projects.remove(repo).orEmpty()
        for ((rule, publications) in old) {
            for (publication in publications) {
                val remaining = publication.minecraft - games
                if (remaining.isNotEmpty()) {
                    add(repo, rule, publication.copy(minecraft = remaining))
                }
            }
        }
        for ((asset, rules) in updates) {
            val publication = asset.publication()
            for (rule in rules) {
                add(repo, rule, publication)
            }
        }
    }

    fun restore(file: File) {
        var migrated = false
        file.source().buffer().use { source ->
            val reader =
                com.squareup.moshi.JsonReader
                    .of(source)
            reader.beginArray()
            while (reader.hasNext()) {
                val row = json.fromJson(reader) as Map<*, *>
                val stored = requireNotNull(ruleAdapter.fromJsonValue(row))
                val rule = stored.copy(type = ruleType(stored.type))
                if (rule.type != stored.type) {
                    migrated = true
                }
                val repo = row["repo"] as String
                row["source"]?.let { source ->
                    sources[repo] = requireNotNull(sourceAdapter.fromJsonValue(source))
                    projects.getOrPut(repo) { linkedMapOf() }[rule] = linkedSetOf()
                }
                for (item in row["releases"] as List<*>) {
                    add(repo, rule, requireNotNull(publicationAdapter.fromJsonValue(item)))
                }
            }
            reader.endArray()
        }
        original = file.canonicalFile
        modified = migrated
    }

    private fun mergedTranslations(
        rule: Rule,
        releases: Set<Publication>,
    ): List<RuleTranslation> {
        val variants = linkedMapOf<RuleTranslation, MutableSet<String>>()
        for (release in releases) {
            for (text in release.translations) {
                val games = release.minecraft.filter { text.minecraft.isEmpty() || it in text.minecraft }
                if (games.isEmpty() && release.minecraft.isNotEmpty()) continue

                val key = text.copy(minecraft = emptyList())
                variants.getOrPut(key) { sortedSetOf() }.addAll(games)
            }
        }
        val translations = rule.translations.toMutableList()
        for ((text, games) in variants) {
            translations.add(text.copy(minecraft = games.toList()))
        }
        return translations.sortedWith(compareBy({ it.language }, { it.minecraft.firstOrNull() }))
    }

    private fun mergedPublications(releases: Set<Publication>): List<Publication> {
        val groups = releases.groupBy { it.url to it.version }
        val links =
            groups.values.map { group ->
                val games = group.flatMapTo(sortedSetOf()) { it.minecraft }
                group.first().copy(minecraft = games.toList())
            }
        return links.sortedWith(compareBy({ it.version }, { it.url }))
    }

    private fun encodeRule(
        repo: String,
        rule: Rule,
        releases: Set<Publication>,
    ): String {
        val row = linkedMapOf<Any?, Any?>()
        row.putAll(ruleAdapter.toJsonValue(rule) as Map<*, *>)
        row.remove("translations")
        row["repo"] = repo
        row["releases"] = mergedPublications(releases)

        val translations = mergedTranslations(rule, releases)
        if (translations.isNotEmpty()) {
            row["translations"] = translations
        }
        val source = sources[repo]
        if (source != null) {
            row["source"] = sourceAdapter.toJsonValue(source)
        }
        return row.entries.joinToString(",\n", "  {\n", "\n  }") { (key, value) ->
            val field =
                when (key) {
                    "releases", "translations" -> encodeEntries(value as List<*>)
                    else -> json.toJson(value)
                }
            "    " + json.toJson(key) + ": " + field
        }
    }

    private fun encodeEntries(entries: List<*>): String {
        if (entries.isEmpty()) return "[]"
        return entries.joinToString(",\n      ", "[\n      ", "\n    ]") { json.toJson(it) }
    }

    fun save(file: File): Boolean {
        if (!modified && original == file.canonicalFile) return false
        check(projects.isNotEmpty()) { "Refusing to write an empty database" }

        val rows = mutableListOf<String>()
        for ((repo, rules) in projects.toSortedMap()) {
            val projectRows = rules.map { (rule, releases) -> encodeRule(repo, rule, releases) }
            rows.addAll(projectRows.sorted())
        }
        val changed = file.writeIfChanged(rows.joinToString(",\n", "[\n", "\n]\n"))
        modified = false
        original = file.canonicalFile
        return changed
    }
}
