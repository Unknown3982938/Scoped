package com.scoped.app.overlay

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.view.accessibility.AccessibilityEvent

class GameInputAccessibilityService : AccessibilityService() {
    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun dispatch(
        x1: Float,
        y1: Float,
        x2: Float,
        y2: Float,
        durationMs: Long,
        onComplete: (Boolean) -> Unit
    ): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(if (x1 == x2 && y1 == y2) x2 + 1f else x2, y2)
        }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, durationMs.coerceAtLeast(1)))
            .build()
        return dispatchGesture(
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
    }

    companion object {
        @Volatile
        private var instance: GameInputAccessibilityService? = null

        fun tap(x: Float, y: Float, onComplete: (Boolean) -> Unit): Boolean =
            instance?.dispatch(x, y, x, y, 80, onComplete) ?: false

        fun drag(
            x1: Float,
            y1: Float,
            x2: Float,
            y2: Float,
            durationMs: Long,
            onComplete: (Boolean) -> Unit
        ): Boolean = instance?.dispatch(x1, y1, x2, y2, durationMs, onComplete) ?: false

        fun connected(): Boolean = instance != null
    }
}
