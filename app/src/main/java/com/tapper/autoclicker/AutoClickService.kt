package com.tapper.autoclicker

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.view.accessibility.AccessibilityEvent

/**
 * Служба доступности: только она в Android может делать тапы/свайпы
 * по другим приложениям и рисовать панель поверх них без отдельного разрешения.
 */
class AutoClickService : AccessibilityService() {

    var overlay: OverlayController? = null
        private set

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        overlay = OverlayController(this)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        overlay?.hide()
        overlay = null
        if (instance === this) instance = null
    }

    companion object {
        var instance: AutoClickService? = null
            private set
    }
}
