package app.bookera.data.repository

import app.bookera.data.local.dao.ReaderRouteDao
import app.bookera.data.local.entity.ReaderRouteEntity
import app.bookera.domain.reader.ReaderRoute
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Remembers which reader renders each EPUB, by file hash. */
class ReaderRouteRepository(
    private val readerRouteDao: ReaderRouteDao
) {
    suspend fun getRoute(fileHash: String): ReaderRoute? = withContext(Dispatchers.IO) {
        readerRouteDao.getByFileHash(fileHash)?.let { ReaderRoute.fromKey(it.engine) }
    }

    suspend fun saveRoute(
        fileHash: String,
        route: ReaderRoute,
        updatedAt: Long = System.currentTimeMillis()
    ) {
        withContext(Dispatchers.IO) {
            readerRouteDao.upsert(
                ReaderRouteEntity(
                    fileHash = fileHash,
                    engine = route.storageKey,
                    updatedAt = updatedAt
                )
            )
        }
    }
}
