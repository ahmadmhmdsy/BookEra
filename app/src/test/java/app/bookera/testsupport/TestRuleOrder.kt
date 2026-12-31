package app.bookera.testsupport

/**
 * Order of the shared rules around the Compose rule (which keeps JUnit's default order, -1).
 * A lower number is further out, so its cleanup runs later.
 */
object TestRuleOrder {
    const val UI_DISPATCHER = -100
    const val TEMP_FILES = -90
    const val CLOSE_APP_DATA = -80
}
