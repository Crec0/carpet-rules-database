package dev.crec.generator.repo

import dev.crec.generator.providers.SourceProvider
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

@Serializable
data class Extension(
    val name: String,
    val source: SourceProvider,

    @SerialName("override-settings-files")
    val overrideSettingsFiles: List<String>?,

    @SerialName("project-id")
    val projectID: String,

    @SerialName("lang-file-path")
    val langFilePath: String? = null,

    @SerialName("rules-root")
    val rulesRoot: String? = null,
)
