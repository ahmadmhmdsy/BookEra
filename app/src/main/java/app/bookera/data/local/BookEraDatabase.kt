package app.bookera.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import app.bookera.data.local.dao.AnnotationDao
import app.bookera.data.local.dao.BookDao
import app.bookera.data.local.dao.CollectionDao
import app.bookera.data.local.dao.PageViewDao
import app.bookera.data.local.dao.ReaderRouteDao
import app.bookera.data.local.dao.ReadingProgressDao
import app.bookera.data.local.dao.WatchedFolderDao
import app.bookera.data.local.entity.AnnotationEntity
import app.bookera.data.local.entity.BookCollectionCrossRef
import app.bookera.data.local.entity.BookEntity
import app.bookera.data.local.entity.CollectionEntity
import app.bookera.data.local.entity.PageViewEntity
import app.bookera.data.local.entity.ReaderRouteEntity
import app.bookera.data.local.entity.ReadingProgressEntity
import app.bookera.data.local.entity.WatchedFolderEntity

@Database(
    entities = [
        BookEntity::class,
        ReadingProgressEntity::class,
        AnnotationEntity::class,
        CollectionEntity::class,
        BookCollectionCrossRef::class,
        WatchedFolderEntity::class,
        PageViewEntity::class,
        ReaderRouteEntity::class
    ],
    version = 7,
    exportSchema = true
)
@TypeConverters(BookEraTypeConverters::class)
abstract class BookEraDatabase : RoomDatabase() {
    abstract fun bookDao(): BookDao
    abstract fun readingProgressDao(): ReadingProgressDao
    abstract fun annotationDao(): AnnotationDao
    abstract fun collectionDao(): CollectionDao
    abstract fun watchedFolderDao(): WatchedFolderDao
    abstract fun pageViewDao(): PageViewDao
    abstract fun readerRouteDao(): ReaderRouteDao

    companion object {
        val MIGRATION_1_2 = object : androidx.room.migration.Migration(1, 2) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reading_progress` (`fileHash` TEXT NOT NULL, `locatorJson` TEXT NOT NULL, `totalProgression` REAL NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`fileHash`))"
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO `reading_progress` (`fileHash`, `locatorJson`, `totalProgression`, `updatedAt`)
                    SELECT `fileHash`, `lastLocatorJson`, `totalProgression`, `addedAtEpochMs`
                    FROM `books`
                    WHERE `lastLocatorJson` IS NOT NULL
                    """.trimIndent()
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `books_v2` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `uri` TEXT NOT NULL, `treeUri` TEXT, `fileHash` TEXT NOT NULL, `displayName` TEXT NOT NULL, `title` TEXT NOT NULL, `author` TEXT, `series` TEXT, `seriesIndex` REAL, `language` TEXT, `format` TEXT NOT NULL, `coverPath` TEXT, `fileSizeBytes` INTEGER NOT NULL, `lastModifiedMs` INTEGER NOT NULL, `folderPath` TEXT, `readingStatus` TEXT NOT NULL, `isFavorite` INTEGER NOT NULL, `isAvailable` INTEGER NOT NULL, `isInTrash` INTEGER NOT NULL, `addedAt` INTEGER NOT NULL, `lastOpenedAt` INTEGER)"
                )
                db.execSQL(
                    """
                    INSERT INTO `books_v2` (`uri`, `treeUri`, `fileHash`, `displayName`, `title`, `author`, `series`, `seriesIndex`, `language`, `format`, `coverPath`, `fileSizeBytes`, `lastModifiedMs`, `folderPath`, `readingStatus`, `isFavorite`, `isAvailable`, `isInTrash`, `addedAt`, `lastOpenedAt`)
                    SELECT `uri`, NULL, `fileHash`, `displayName`, `title`, `author`, `series`, `seriesIndex`, `language`, `format`, `coverCachePath`, 0, 0, NULL, 'NONE', 0, 1, 0, `addedAtEpochMs`, `lastOpenedEpochMs`
                    FROM `books`
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE `books`")
                db.execSQL("ALTER TABLE `books_v2` RENAME TO `books`")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_fileHash` ON `books` (`fileHash`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_readingStatus` ON `books` (`readingStatus`)")
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_books_folderPath` ON `books` (`folderPath`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `annotations` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `fileHash` TEXT NOT NULL, `kind` TEXT NOT NULL, `locatorJson` TEXT NOT NULL, `endLocatorJson` TEXT, `quotedText` TEXT, `noteText` TEXT, `colorKey` TEXT NOT NULL, `bookTitleSnapshot` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE INDEX IF NOT EXISTS `index_annotations_fileHash` ON `annotations` (`fileHash`)")
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `collections` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `createdAt` INTEGER NOT NULL)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `book_collection_cross_ref` (`collectionId` INTEGER NOT NULL, `fileHash` TEXT NOT NULL, PRIMARY KEY(`collectionId`, `fileHash`))"
                )
                db.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_book_collection_cross_ref_fileHash` ON `book_collection_cross_ref` (`fileHash`)"
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `watched_folders` (`treeUri` TEXT NOT NULL, `displayName` TEXT NOT NULL, `lastScannedAt` INTEGER NOT NULL, `bookCount` INTEGER NOT NULL, PRIMARY KEY(`treeUri`))"
                )
            }
        }

        val MIGRATION_2_3 = object : androidx.room.migration.Migration(2, 3) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `annotations` ADD COLUMN `isOrphaned` INTEGER NOT NULL DEFAULT 0"
                )
            }
        }

        val MIGRATION_3_4 = object : androidx.room.migration.Migration(3, 4) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "ALTER TABLE `books` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0"
                )
                db.execSQL(
                    "UPDATE `books` SET `updatedAt` = COALESCE(`lastOpenedAt`, `addedAt`)"
                )
            }
        }

        val MIGRATION_4_5 = object : androidx.room.migration.Migration(4, 5) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `annotations` ADD COLUMN `rects` TEXT")
            }
        }

        val MIGRATION_5_6 = object : androidx.room.migration.Migration(5, 6) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `page_views` (`fileHash` TEXT NOT NULL, `marginLeft` REAL NOT NULL, `marginTop` REAL NOT NULL, `marginRight` REAL NOT NULL, `marginBottom` REAL NOT NULL, `splitSpreads` INTEGER NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`fileHash`))"
                )
            }
        }

        val MIGRATION_6_7 = object : androidx.room.migration.Migration(6, 7) {
            override fun migrate(db: androidx.sqlite.db.SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `reader_routes` (`fileHash` TEXT NOT NULL, `engine` TEXT NOT NULL, `updatedAt` INTEGER NOT NULL, PRIMARY KEY(`fileHash`))"
                )
            }
        }
    }
}
