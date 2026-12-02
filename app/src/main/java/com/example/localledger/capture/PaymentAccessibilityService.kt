package com.example.localledger.capture

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import com.example.localledger.domain.capture.PaymentPackages
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject

@AndroidEntryPoint
class PaymentAccessibilityService : AccessibilityService() {
    @Inject lateinit var coordinator: CaptureCoordinator

    private val main = Handler(Looper.getMainLooper())
    private var pending: Runnable? = null
    private var burstStartAt = 0L

    override fun onServiceConnected() {
        super.onServiceConnected()
        val info = serviceInfo ?: AccessibilityServiceInfo()
        serviceInfo = info.apply {
            packageNames = PaymentPackages.ALL
            eventTypes = AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED or AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = AccessibilityServiceInfo.FLAG_REPORT_VIEW_IDS or
                AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS or
                AccessibilityServiceInfo.FLAG_INCLUDE_NOT_IMPORTANT_VIEWS
            notificationTimeout = 200
        }
        coordinator.onConnected(this)
    }

    override fun onDestroy() {
        pending?.let { main.removeCallbacks(it) }
        pending = null
        burstStartAt = 0L
        coordinator.onDisconnected()
        super.onDestroy()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!::coordinator.isInitialized || event == null) return
        val flags = coordinator.flags()
        if (!flags.loaded) {
            coordinator.warm()
            return
        }
        if (!flags.master) return
        val type = event.eventType
        if (type != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED &&
            type != AccessibilityEvent.TYPE_WINDOW_CONTENT_CHANGED
        ) {
            return
        }
        val packageName = event.packageName?.toString().orEmpty()
        if (packageName !in PaymentPackages.ALL || !flags.allows(packageName)) return
        val className = event.className?.toString().orEmpty()
        if (className.contains("password", ignoreCase = true) || className.contains("Pwd")) return
        // Debounce animations, but cap total wait at MAX_WAIT_MS so continuous updates never starve capture.
        val now = android.os.SystemClock.uptimeMillis()
        if (burstStartAt == 0L) burstStartAt = now
        val remaining = (burstStartAt + MAX_WAIT_MS - now).coerceAtLeast(0L)
        val delay = if (type == AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) {
            minOf(STATE_DEBOUNCE_MS, remaining)
        } else {
            minOf(CONTENT_DEBOUNCE_MS, remaining)
        }
        pending?.let { main.removeCallbacks(it) }
        val task = Runnable {
            pending = null
            burstStartAt = 0L
            if (!coordinator.flags().master) return@Runnable
            val node = coordinator.snapshotOf(this, packageName) ?: return@Runnable
            coordinator.onSnapshot(packageName, node)
        }
        pending = task
        main.postDelayed(task, delay)
    }

    override fun onInterrupt() = Unit

    private companion object {
        const val STATE_DEBOUNCE_MS = 280L
        const val CONTENT_DEBOUNCE_MS = 380L
        const val MAX_WAIT_MS = 900L
    }
}
