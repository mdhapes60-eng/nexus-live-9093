package com.nexus.assistant

import android.accessibilityservice.AccessibilityService
import android.view.accessibility.AccessibilityEvent

/**
 * Permission-gated foundation only. This version deliberately does not inspect
 * screen text or perform gestures; those capabilities will be added with
 * explicit user controls and confirmation in a later release.
 */
class NexusAccessibilityService : AccessibilityService() {
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Intentionally no screen content collection or automatic actions.
    }

    override fun onInterrupt() {
        // Nothing to interrupt in this permission-foundation release.
    }
}
