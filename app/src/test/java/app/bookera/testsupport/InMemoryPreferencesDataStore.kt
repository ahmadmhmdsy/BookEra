package app.bookera.testsupport

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/**
 * Settings store for tests that do not test the settings file itself.
 *
 * The file-backed DataStore replaces its file with a rename, which Windows refuses while another
 * coroutine is reading it. `SettingsRepository(context)` also keeps one store per process, inside
 * the first test's temporary folder, so settings leak from test to test.
 */
class InMemoryPreferencesDataStore : DataStore<Preferences> {
    private val state = MutableStateFlow(emptyPreferences())
    private val writeLock = Mutex()

    override val data: Flow<Preferences> = state

    override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
        writeLock.withLock {
            transform(state.value).toPreferences().also { state.value = it }
        }
}
