package app.bookera.ui.screens.reader

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.KeyEvent
import android.view.WindowManager
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.dp
import app.bookera.domain.model.ReaderOrientation
import kotlin.math.abs

class VolumeKeyPageTurnBridge {
    @Volatile
    var isEnabled: Boolean = false

    @Volatile
    var onVolumeUp: (() -> Unit)? = null

    @Volatile
    var onVolumeDown: (() -> Unit)? = null

    fun handleKeyEvent(keyCode: Int, action: Int, repeatCount: Int): Boolean {
        if (!isEnabled) return false
        return when (keyCode) {
            KeyEvent.KEYCODE_VOLUME_UP -> {
                if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) {
                    onVolumeUp?.invoke()
                }
                true
            }
            KeyEvent.KEYCODE_VOLUME_DOWN -> {
                if (action == KeyEvent.ACTION_DOWN && repeatCount == 0) {
                    onVolumeDown?.invoke()
                }
                true
            }
            else -> false
        }
    }
}

val LocalVolumeKeyBridge = staticCompositionLocalOf<VolumeKeyPageTurnBridge?> { null }

fun computeExtraDimAlpha(
    followSystem: Boolean,
    manualBrightness: Float
): Float {
    if (followSystem || manualBrightness >= 0.02f) return 0f
    return ((0.02f - manualBrightness) / 0.77f).coerceIn(0f, 0.75f)
}

fun formatBrightnessLabelPercent(brightness: Float): Int {
    // Map -0.75..1.0 cleanly for user feedback: negative range = extra dim (-75%..0%), 0..100% normal
    return if (brightness < 0f) {
        (brightness * 100f).toInt().coerceIn(-75, -1)
    } else {
        (brightness * 100f).toInt().coerceIn(0, 100)
    }
}

@Composable
fun ApplyReaderHardwareEffects(
    brightnessFollowSystem: Boolean,
    manualBrightness: Float,
    orientation: ReaderOrientation,
    keepScreenOn: Boolean,
    volumeKeysTurnPages: Boolean,
    onVolumeUp: () -> Unit,
    onVolumeDown: () -> Unit
) {
    val context = LocalContext.current
    val view = LocalView.current
    val activity = findActivity(context)
    val volumeBridge = LocalVolumeKeyBridge.current

    val latestOnVolumeUp by rememberUpdatedState(onVolumeUp)
    val latestOnVolumeDown by rememberUpdatedState(onVolumeDown)

    SideEffect {
        val window = activity?.window
        if (window != null) {
            val lp = window.attributes
            val desiredBrightness = if (brightnessFollowSystem) {
                WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            } else {
                manualBrightness.coerceIn(0.01f, 1.0f)
            }
            if (lp.screenBrightness != desiredBrightness) {
                lp.screenBrightness = desiredBrightness
                window.attributes = lp
            }
        }
    }

    DisposableEffect(activity) {
        onDispose {
            val window = activity?.window ?: return@onDispose
            val lp = window.attributes
            if (lp.screenBrightness != WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE) {
                lp.screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
                window.attributes = lp
            }
        }
    }

    DisposableEffect(activity, view, keepScreenOn) {
        val window = activity?.window
        view.keepScreenOn = keepScreenOn
        if (keepScreenOn) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            view.keepScreenOn = false
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    DisposableEffect(activity, orientation) {
        if (activity != null) {
            val requested = when (orientation) {
                ReaderOrientation.AUTO -> ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
                ReaderOrientation.PORTRAIT -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_PORTRAIT
                ReaderOrientation.LANDSCAPE -> ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
                ReaderOrientation.LOCKED -> ActivityInfo.SCREEN_ORIENTATION_LOCKED
            }
            if (activity.requestedOrientation != requested) {
                activity.requestedOrientation = requested
            }
        }
        onDispose {
            if (activity != null && activity.requestedOrientation != ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED) {
                activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            }
        }
    }

    DisposableEffect(volumeBridge, volumeKeysTurnPages) {
        if (volumeBridge != null) {
            volumeBridge.isEnabled = volumeKeysTurnPages
            volumeBridge.onVolumeUp = { latestOnVolumeUp() }
            volumeBridge.onVolumeDown = { latestOnVolumeDown() }
        }
        onDispose {
            if (volumeBridge != null) {
                volumeBridge.isEnabled = false
                volumeBridge.onVolumeUp = null
                volumeBridge.onVolumeDown = null
            }
        }
    }
}

@Composable
fun Modifier.startEdgeBrightnessSwipe(
    isRtlEdge: Boolean,
    onBrightnessDragDelta: (Float) -> Unit,
    onBrightnessDragActiveChange: (Boolean) -> Unit
): Modifier {
    val density = LocalDensity.current
    val edgeWidthPx = with(density) { 44.dp.toPx() }
    val latestIsRtl by rememberUpdatedState(isRtlEdge)
    val latestOnDelta by rememberUpdatedState(onBrightnessDragDelta)
    val latestOnActiveChange by rememberUpdatedState(onBrightnessDragActiveChange)

    return this.pointerInput(edgeWidthPx) {
        val touchSlop = viewConfiguration.touchSlop
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            val width = size.width.toFloat().coerceAtLeast(1f)
            val height = size.height.toFloat().coerceAtLeast(1f)
            val inStartEdge = if (latestIsRtl) {
                down.position.x >= width - edgeWidthPx
            } else {
                down.position.x <= edgeWidthPx
            }
            if (!inStartEdge) return@awaitEachGesture

            var accumX = 0f
            var accumY = 0f
            var decided = false
            var captured = false

            while (true) {
                val event = awaitPointerEvent()
                val pointer = event.changes.firstOrNull { it.id == down.id } ?: break
                if (!pointer.pressed) break

                val delta = pointer.positionChange()
                if (!decided) {
                    accumX += delta.x
                    accumY += delta.y
                    val absX = abs(accumX)
                    val absY = abs(accumY)
                    if (absY > touchSlop && absY > absX * 1.25f) {
                        decided = true
                        captured = true
                        latestOnActiveChange(true)
                        val brightnessDelta = -accumY / (height * 0.6f)
                        latestOnDelta(brightnessDelta)
                        pointer.consume()
                    } else if (absX > touchSlop && absX >= absY) {
                        // Horizontal page swipe: yield completely
                        decided = true
                        captured = false
                        break
                    }
                } else if (captured && delta.y != 0f) {
                    val brightnessDelta = -delta.y / (height * 0.6f)
                    latestOnDelta(brightnessDelta)
                    pointer.consume()
                }
            }

            if (captured) {
                latestOnActiveChange(false)
            }
        }
    }
}

internal tailrec fun findActivity(context: Context): Activity? = when (context) {
    is Activity -> context
    is ContextWrapper -> findActivity(context.baseContext)
    else -> null
}
