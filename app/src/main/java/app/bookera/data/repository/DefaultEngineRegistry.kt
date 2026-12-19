package app.bookera.data.repository

import app.bookera.core.contracts.BookFormat
import app.bookera.core.contracts.DocumentEngine
import app.bookera.core.contracts.EngineRegistry

class DefaultEngineRegistry(
    engines: List<DocumentEngine> = emptyList()
) : EngineRegistry {
    private val enginesByFormat: Map<BookFormat, DocumentEngine> = buildMap {
        for (engine in engines) {
            for (format in engine.formats) {
                put(format, engine)
            }
        }
    }

    override fun engineFor(format: BookFormat): DocumentEngine? = enginesByFormat[format]
}
