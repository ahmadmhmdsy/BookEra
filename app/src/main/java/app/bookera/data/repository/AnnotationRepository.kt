package app.bookera.data.repository

import androidx.paging.Pager
import androidx.paging.PagingConfig
import androidx.paging.PagingData
import androidx.paging.map
import app.bookera.data.local.dao.AnnotationDao
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.domain.model.AnnotationFilter
import app.bookera.domain.model.BookAnnotation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext

class AnnotationRepository(
    private val annotationDao: AnnotationDao
) {
    fun observePagedAnnotations(
        filter: AnnotationFilter = AnnotationFilter()
    ): Flow<PagingData<BookAnnotation>> =
        Pager(
            config = PagingConfig(pageSize = 30, enablePlaceholders = false),
            pagingSourceFactory = {
                annotationDao.pagingAnnotations(
                    fileHash = filter.fileHash,
                    colorKey = filter.colorKey,
                    kind = filter.kind
                )
            }
        ).flow.map { pagingData ->
            pagingData.map { it.toDomain() }
        }.flowOn(Dispatchers.IO)

    fun observeAnnotationsForBook(fileHash: String): Flow<List<BookAnnotation>> =
        annotationDao.observeByFileHash(fileHash)
            .map { rows -> rows.map { it.toDomain() } }
            .flowOn(Dispatchers.IO)

    suspend fun getAnnotationsForBook(fileHash: String): List<BookAnnotation> =
        withContext(Dispatchers.IO) {
            annotationDao.getListByFileHash(fileHash).map { it.toDomain() }
        }

    suspend fun getFilteredAnnotations(
        filter: AnnotationFilter = AnnotationFilter()
    ): List<BookAnnotation> = withContext(Dispatchers.IO) {
        annotationDao.getAllFiltered(
            colorKey = filter.colorKey,
            kind = filter.kind
        ).map { it.toDomain() }
    }

    suspend fun saveAnnotation(annotation: BookAnnotation): Long = withContext(Dispatchers.IO) {
        annotationDao.insert(annotation.toEntity())
    }

    suspend fun updateAnnotation(annotation: BookAnnotation) = withContext(Dispatchers.IO) {
        annotationDao.update(annotation.toEntity())
    }

    suspend fun deleteAnnotation(annotationId: Long) = withContext(Dispatchers.IO) {
        annotationDao.deleteById(annotationId)
    }

    private fun AnnotationEntity.toDomain(): BookAnnotation = BookAnnotation(
        id = id,
        fileHash = fileHash,
        kind = kind,
        locator = locatorJson,
        endLocator = endLocatorJson,
        quotedText = quotedText,
        noteText = noteText,
        colorKey = colorKey,
        isOrphaned = isOrphaned,
        bookTitleSnapshot = bookTitleSnapshot,
        createdAt = createdAt,
        updatedAt = updatedAt,
        rects = rects.orEmpty()
    )

    private fun BookAnnotation.toEntity(): AnnotationEntity = AnnotationEntity(
        id = id,
        fileHash = fileHash,
        kind = kind,
        locatorJson = locator,
        endLocatorJson = endLocator,
        quotedText = quotedText,
        noteText = noteText,
        colorKey = colorKey,
        isOrphaned = isOrphaned,
        bookTitleSnapshot = bookTitleSnapshot,
        createdAt = createdAt,
        updatedAt = updatedAt,
        rects = rects.ifEmpty { null }
    )
}
