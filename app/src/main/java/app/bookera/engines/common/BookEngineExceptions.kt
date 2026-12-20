package app.bookera.engines.common

import java.io.IOException

sealed class BookOpenException(
    message: String,
    cause: Throwable? = null
) : IOException(message, cause)

class BookFileUnavailableException(
    message: String,
    cause: Throwable? = null
) : BookOpenException(message, cause)

class BookCorruptedException(
    message: String,
    cause: Throwable? = null
) : BookOpenException(message, cause)

class BookTooLargeException(
    message: String,
    cause: Throwable? = null
) : BookOpenException(message, cause)
