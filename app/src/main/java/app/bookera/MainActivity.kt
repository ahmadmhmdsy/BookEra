package app.bookera

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.KeyEvent
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import app.bookera.BookEraApplication
import app.bookera.data.scan.ExternalBookIntentOpener
import app.bookera.ui.BookEraApp
import app.bookera.ui.screens.reader.LocalVolumeKeyBridge
import app.bookera.ui.screens.reader.VolumeKeyPageTurnBridge
import org.readium.r2.navigator.epub.EpubNavigatorFragment

class MainActivity : AppCompatActivity() {

    private val volumeKeyBridge = VolumeKeyPageTurnBridge()
    private var pendingBookIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        // Restored navigator fragments must be constructible after rotation/process death;
        // ReadiumReaderHost always replaces them with a fresh instance tied to the current book.
        supportFragmentManager.fragmentFactory = EpubNavigatorFragment.createDummyFactory()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as BookEraApplication).container

        val restoredUri = savedInstanceState?.getString(KEY_PENDING_EXTERNAL_URI)
        if (!restoredUri.isNullOrBlank()) {
            // A configuration change or process recreation happened while the
            // incoming book was still being resolved: keep it pending so the
            // Open With request is not dropped.
            val restoredData = Uri.parse(restoredUri)
            val restoredMime = savedInstanceState.getString(KEY_PENDING_EXTERNAL_MIME)
            pendingBookIntent = Intent(Intent.ACTION_VIEW).apply {
                if (restoredMime != null) {
                    setDataAndType(restoredData, restoredMime)
                } else {
                    data = restoredData
                }
            }
        } else if (savedInstanceState == null &&
            ExternalBookIntentOpener.extractIncomingBookIntent(intent) != null
        ) {
            pendingBookIntent = intent
        }

        lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) {
                    appContainer.scanCoordinator.scanOnStartOrForeground()
                }
            }
        )

        setContent {
            CompositionLocalProvider(LocalVolumeKeyBridge provides volumeKeyBridge) {
                BookEraApp(
                    appContainer = appContainer,
                    externalIntent = pendingBookIntent,
                    onExternalIntentConsumed = { pendingBookIntent = null }
                )
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        if (ExternalBookIntentOpener.extractIncomingBookIntent(intent) != null) {
            pendingBookIntent = intent
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        val pending = pendingBookIntent ?: return
        val request = ExternalBookIntentOpener.extractIncomingBookIntent(pending) ?: return
        outState.putString(KEY_PENDING_EXTERNAL_URI, request.uri.toString())
        outState.putString(KEY_PENDING_EXTERNAL_MIME, request.mimeType)
    }

    /** Test hook: URI of the external book still being resolved, if any. */
    internal fun pendingExternalBookUri(): Uri? =
        pendingBookIntent?.let { ExternalBookIntentOpener.extractIncomingBookIntent(it)?.uri }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (volumeKeyBridge.handleKeyEvent(event.keyCode, event.action, event.repeatCount)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private companion object {
        const val KEY_PENDING_EXTERNAL_URI = "bookera.pending_external_uri"
        const val KEY_PENDING_EXTERNAL_MIME = "bookera.pending_external_mime"
    }
}
