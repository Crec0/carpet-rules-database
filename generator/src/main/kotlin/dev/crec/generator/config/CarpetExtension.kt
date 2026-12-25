package dev.crec.generator.config

data class CarpetExtension(
    val name: String,
    val source: PublicationSource,
    val repo: String = "",
    val projectId: String = repo,
    val parser: String = "annotations",
    val isBaseMod: Boolean = false,
    val annotations: List<String> = emptyList(),
    val settingsFiles: List<String> = emptyList(),
    val langFilePath: String? = null,
    val rulesRoot: String? = null,
    val sourceFallback: Boolean = false,
    val repositoryHost: PublicationSource? = source.takeIf { it.gitHost },
) {
    fun isSettings(path: String) = path.endsWith("Settings", true) || path in settingsFiles
}
