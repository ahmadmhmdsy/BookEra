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

/** The book is locked. [wrongPassword] is true when a password was given and did not open it. */
class BookPasswordException(
    val wrongPassword: Boolean,
    cause: Throwable? = null
) : BookOpenException("The book needs a password", cause)

class BookTooLargeException(
    message: String,
    cause: Throwable? = null
) : BookOpenException(message, cause)
