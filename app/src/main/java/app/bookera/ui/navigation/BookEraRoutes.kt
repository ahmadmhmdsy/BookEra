package app.bookera.ui.navigation

import kotlinx.serialization.Serializable

sealed interface BookEraRoute {
    @Serializable
    data object Library : BookEraRoute

    @Serializable
    data class Reader(
        val fileHash: String,
        val locatorJson: String? = null,
        /** JSON of [TransientReaderBook] for books opened from a one-time grant. */
        val transientBookJson: String? = null
    ) : BookEraRoute

    @Serializable
    data object Settings : BookEraRoute

    @Serializable
    data object About : BookEraRoute

    @Serializable
    data object Diagnostics : BookEraRoute

    @Serializable
    data object AllFilesAccessExplanation : BookEraRoute
}

/**
 * A book opened from a one-time content grant. It has no library row, so the
 * route carries everything the reader needs; [format] is the BookFormat name.
 */
@Serializable
data class TransientReaderBook(
    val uri: String,
    val fileHash: String,
    val displayName: String,
    val title: String,
    val author: String? = null,
    val format: String,
    val fileSizeBytes: Long,
    val lastModifiedMs: Long,
    val folderPath: String? = null
)
