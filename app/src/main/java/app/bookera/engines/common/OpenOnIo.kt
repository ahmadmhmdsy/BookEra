package app.bookera.engines.common

import app.bookera.core.contracts.OpenedDocument
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Runs [open] on the IO dispatcher. When the caller is cancelled just as the book has opened, nobody
 * receives the document, so it is closed here together with its files.
 */
internal suspend fun openOnIo(open: CoroutineScope.() -> OpenedDocument): OpenedDocument {
    var opened: OpenedDocument? = null
    try {
        return withContext(Dispatchers.IO) { open().also { opened = it } }
    } catch (err: Throwable) {
        opened?.close()
        throw err
    }
}
