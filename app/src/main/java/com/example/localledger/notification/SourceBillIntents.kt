package com.example.localledger.notification

import android.app.ActivityOptions
import android.app.PendingIntent
import android.os.Build
import android.service.notification.StatusBarNotification

data class BillFocus(
    val sbnKey: String,
    val draftId: String = "",
)

/**
 * Holds the payment notification's [contentIntent] so a reminder can open that bill.
 * The intent stays on device. Nothing is uploaded.
 */
object SourceBillIntents {
    private const val LIMIT = 32
    const val FOCUS_WINDOW_MILLIS = 10 * 60 * 1000L
    private val intents = LinkedHashMap<String, PendingIntent>()

    @Volatile
    private var service: PaymentNotificationListenerService? = null

    @Volatile
    private var focused: BillFocus? = null

    @Volatile
    private var focusedAt: Long = 0L

    fun attach(listener: PaymentNotificationListenerService) {
        service = listener
    }

    fun detach(listener: PaymentNotificationListenerService) {
        if (service === listener) service = null
    }

    fun remember(key: String, intent: PendingIntent) {
        if (key.isBlank()) return
        synchronized(intents) {
            intents.remove(key)
            intents[key] = intent
            while (intents.size > LIMIT) {
                val eldest = intents.keys.firstOrNull() ?: break
                intents.remove(eldest)
            }
        }
    }

    fun rememberActive(notifications: Array<StatusBarNotification>?) {
        notifications.orEmpty().forEach { notification ->
            val key = notification.key ?: return@forEach
            val intent = notification.notification?.contentIntent ?: return@forEach
            remember(key, intent)
        }
    }

    fun send(key: String, draftId: String = ""): Boolean {
        if (key.isBlank()) return false
        focused = BillFocus(sbnKey = key, draftId = draftId)
        focusedAt = System.currentTimeMillis()
        val cached = synchronized(intents) { intents[key] }
        if (cached != null && fire(cached)) return true
        val fresh = service?.findContentIntent(key) ?: return false
        remember(key, fresh)
        return fire(fresh)
    }

    fun peekFocus(now: Long = System.currentTimeMillis()): BillFocus? {
        val current = focused ?: return null
        if (now - focusedAt > FOCUS_WINDOW_MILLIS) {
            focused = null
            return null
        }
        return current
    }

    fun clearFocus() {
        focused = null
    }

    private fun fire(intent: PendingIntent): Boolean {
        return try {
            if (Build.VERSION.SDK_INT >= 34) {
                val options = ActivityOptions.makeBasic()
                    .setPendingIntentBackgroundActivityStartMode(
                        ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED,
                    )
                    .toBundle()
                intent.send(null, 0, null, null, null, null, options)
            } else {
                intent.send()
            }
            true
        } catch (_: PendingIntent.CanceledException) {
            false
        } catch (_: Exception) {
            false
        }
    }
}
