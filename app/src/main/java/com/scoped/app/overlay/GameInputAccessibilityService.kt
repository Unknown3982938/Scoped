package com.scoped.app.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

/**
 * Sends a single tap, only when Scoped's scope button asks for one.
 *
 * Android cancels a gesture injected by an accessibility service whenever a real finger event
 * arrives (for example while the joystick is being dragged). That is an OS rule, so the caller
 * must be ready for [tap] to report "not completed" and retry; it is also why "Direct touch" mode
 * (no injection at all) is the only fully multi-touch-safe way to use the scope button.
 */
class GameInputAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onUnbind(intent: android.content.Intent?): Boolean {
        if (instance === this) instance = null
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun dispatch(x: Float, y: Float, onComplete: (Boolean) -> Unit): Boolean {
        // Same shape as the first version that worked on your phone: a 1px stroke, 120 ms.
        // (A zero-length 50 ms stroke was cancelled by Android in testing.)
        val path = Path().apply {
            moveTo(x, y)
            lineTo(x + 1f, y)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, TAP_MS))
            .build()
        return try {
            dispatchGesture(
                gesture,
                object : GestureResultCallback() {
                    override fun onCompleted(gestureDescription: GestureDescription?) {
                        onComplete(true)
                    }

                    override fun onCancelled(gestureDescription: GestureDescription?) {
                        onComplete(false)
                    }
                },
                null
            )
        } catch (e: RuntimeException) {
            false
        }
    }

    companion object {
        private const val TAP_MS = 120L

        @Volatile
        private var instance: GameInputAccessibilityService? = null

        /** Returns false if the tap could not even be queued. [onComplete] runs on the main thread. */
        fun tap(x: Float, y: Float, onComplete: (Boolean) -> Unit): Boolean =
            instance?.dispatch(x, y, onComplete) ?: false

        fun connected(): Boolean = instance != null
    }
}
