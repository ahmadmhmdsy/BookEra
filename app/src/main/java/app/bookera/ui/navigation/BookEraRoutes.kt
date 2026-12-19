package app.bookera.ui.navigation

import kotlinx.serialization.Serializable

sealed interface BookEraRoute {
    @Serializable
    data object Library : BookEraRoute

    @Serializable
    data class Reader(
        val fileHash: String,
        val locatorJson: String? = null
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
