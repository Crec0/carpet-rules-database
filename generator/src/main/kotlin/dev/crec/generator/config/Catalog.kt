package dev.crec.generator.config

import org.tomlj.Toml
import org.tomlj.TomlArray
import org.tomlj.TomlTable
import java.io.File

object Catalog {
    private const val BASE = "carpet"
    private const val HEADER = "carpet-extension"
    private val keys =
        setOf(
            "display-name",
            "jar-publisher",
            "repository",
            "project-id",
            "parser",
            "source-fallback",
            "repository-host",
            "settings-files",
            "lang-file-path",
            "rules-root",
            "rule-annotation-overrides",
        )

    private fun validRepository(
        path: String,
        source: PublicationSource,
    ): Boolean {
        val parts = path.split('/')
        return parts.size >= 2 &&
            (parts.size == 2 || source == PublicationSource.GITLAB) &&
            parts.all { it !in setOf(".", "..") && it.matches(Regex("""[\w.-]+""")) }
    }

    private val segment = Regex("""[\w$-]+""")
    private val identifier = Regex("""[a-zA-Z_$][\w$]*""")

    fun load(path: String): List<CarpetExtension> =
        try {
            parse(File(path).readText())
        } catch (e: IllegalArgumentException) {
            throw IllegalArgumentException("$path: ${e.message}", e)
        }

    fun parse(text: String): List<CarpetExtension> {
        val doc = Toml.parse(text)
        require(!doc.hasErrors()) { doc.errors().joinToString("\n") }
        val unknown = doc.keySet() - setOf(BASE, HEADER)
        require(unknown.isEmpty()) { "Unknown catalog keys $unknown. Expected [$BASE] or [[$HEADER]]" }
        val repos = mutableSetOf<String>()
        val projects = mutableSetOf<Pair<PublicationSource, String>>()

        fun readProject(
            label: String,
            value: Any?,
            isBaseMod: Boolean,
        ): CarpetExtension {
            try {
                val table = value as? TomlTable ?: error("Expected a single table")
                val entry = read(table, isBaseMod = isBaseMod)
                require(repos.add(entry.repo.lowercase())) { "Duplicate repository ${entry.repo}" }
                require(projects.add(entry.source to entry.projectId)) {
                    "Duplicate project-id ${entry.projectId}"
                }
                return entry
            } catch (e: RuntimeException) {
                throw IllegalArgumentException("$label: ${e.message}", e)
            }
        }
        return buildList {
            if (doc.contains(BASE)) {
                add(readProject("[$BASE]", doc.get(BASE), true))
            }
            if (doc.contains(HEADER)) {
                val tables = doc.get(HEADER)
                require(tables is TomlArray && tables.size() > 0) { "Expected [[$HEADER]]" }
                for (i in 0 until tables.size()) {
                    add(readProject("[[$HEADER]] #${i + 1}", tables.get(i), false))
                }
            }
            require(isNotEmpty()) { "Expected [$BASE] or [[$HEADER]]" }
        }
    }

    private fun read(
        table: TomlTable,
        isBaseMod: Boolean,
    ): CarpetExtension {
        val unknown = table.keySet() - keys
        require(unknown.isEmpty()) { "Unknown keys $unknown" }

        fun string(key: String): String? {
            val v = table.get(key) ?: return null
            require(v is String && v.isNotBlank() && v == v.trim()) {
                "$key must be a nonblank, trimmed string"
            }
            return v
        }

        fun strings(key: String): List<String> {
            val values = table.get(key) ?: return emptyList()
            require(values is TomlArray && values.size() > 0) { "$key must be a nonempty array of strings" }
            val list = List(values.size()) { values.get(it) as? String ?: error("$key must contain strings") }
            require(list.distinct().size == list.size) { "Duplicate value in $key" }
            return list
        }

        val name = requireNotNull(string("display-name")) { "Missing display-name" }
        val repo = requireNotNull(string("repository")) { "Missing repository" }
        val host = string("jar-publisher") ?: error("Missing jar-publisher")
        val source =
            PublicationSource.entries.singleOrNull { it.name.lowercase() == host }
                ?: error("Unknown jar-publisher $host")
        val repositoryHost =
            string("repository-host")?.let { hostName ->
                val git =
                    PublicationSource.entries.singleOrNull { it.gitHost && it.name.lowercase() == hostName }
                require(git != null && (!source.gitHost || git == source)) {
                    "repository-host must be github, gitlab or codeberg and match any Git release host"
                }
                git
            } ?: source.takeIf { it.gitHost }
        require(validRepository(repo, repositoryHost ?: source)) { "Invalid repository $repo" }
        val fallback = table.get("source-fallback") ?: false
        require(fallback is Boolean && (!fallback || repositoryHost != null)) {
            "source-fallback must be a boolean and requires a Git source or repository-host"
        }
        val id = string("project-id") ?: if (source.gitHost) repo else error("Missing project-id for $host")
        require(
            when (source) {
                PublicationSource.MODRINTH -> id.matches(Regex("[A-Za-z0-9_-]+"))
                PublicationSource.CURSEFORGE -> id.matches(Regex("[1-9][0-9]*"))
                else -> validRepository(id, source)
            },
        ) {
            "Invalid $host project-id $id"
        }
        val parser = string("parser") ?: "annotations"
        require(parser in setOf("annotations", "rulefactory")) { "Unknown parser $parser" }

        fun validPath(path: String) = path.split('/').all { segment.matches(it) }
        val settings = strings("settings-files")
        require(settings.all(::validPath)) {
            "settings-files requires slash-separated class paths without extensions"
        }
        val lang = string("lang-file-path")
        require(
            lang == null ||
                (
                    validPath(lang.substringBeforeLast('.', "")) &&
                        lang.substringAfterLast('.') in setOf("json", "json5", "yaml", "yml")
                ),
        ) {
            "Invalid lang-file-path"
        }
        val root = string("rules-root")
        require(root == null || root.split('.').all { segment.matches(it) }) { "Invalid rules-root" }
        val annotations = strings("rule-annotation-overrides")
        require(annotations.all { identifier.matches(it) }) { "Invalid rule-annotation-overrides" }
        return CarpetExtension(
            name,
            source,
            repo,
            id,
            parser,
            isBaseMod,
            annotations,
            settings,
            lang,
            root,
            sourceFallback = fallback,
            repositoryHost = repositoryHost,
        )
    }
}
