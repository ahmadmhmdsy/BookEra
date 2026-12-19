package com.example

import android.content.Intent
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

class MainActivity : AppCompatActivity() {

    private val volumeKeyBridge = VolumeKeyPageTurnBridge()
    private var pendingBookIntent by mutableStateOf<Intent?>(null)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val appContainer = (application as BookEraApplication).container

        if (savedInstanceState == null && ExternalBookIntentOpener.extractIncomingBookIntent(intent) != null) {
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

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (volumeKeyBridge.handleKeyEvent(event.keyCode, event.action, event.repeatCount)) {
            return true
        }
        return super.dispatchKeyEvent(event)
    }
}
