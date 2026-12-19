package app.bookera.engines.common

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Releases engine resources (renderers, file descriptors, zip files) off the caller's thread,
 * so closing a book never blocks the UI while a page render still holds the engine's lock.
 */
internal object EngineCloseScope : CoroutineScope by CoroutineScope(SupervisorJob() + Dispatchers.IO)
