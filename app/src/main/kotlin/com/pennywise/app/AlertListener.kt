package com.pennywise.app

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.pennywise.core.SourceKind
import java.util.concurrent.Executors

/**
 * Android passes every notification here once you turn on access. Notifications from apps you
 * haven't chosen are dropped before their content is looked at. Nothing is ever logged.
 */
class AlertListener : NotificationListenerService() {
    private val worker = Executors.newSingleThreadExecutor()

    /** Catches up on alerts that arrived while the service was off and are still showing. */
    override fun onListenerConnected() {
        val showing = runCatching { activeNotifications }.getOrNull() ?: return
        showing.sortedBy { it.postTime }.forEach(::handle)
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) = handle(sbn)

    private fun handle(sbn: StatusBarNotification) = worker.execute {
        val ledger = Ledger.get(this)
        if (!ledger.isTracked(sbn.packageName)) return@execute
        val notification = sbn.notification
        if (notification.flags and Notification.FLAG_GROUP_SUMMARY != 0) return@execute

        val extras = notification.extras
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString().orEmpty()
        val short = extras.getCharSequence(Notification.EXTRA_TEXT)?.toString().orEmpty()
        val long = extras.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString().orEmpty()
        val text = if (short in long) long else "$short\n$long".trim()
        ledger.capture(sbn.packageName, kindOf(sbn.packageName), title, text, sbn.postTime)
    }

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }

    companion object {
        private val EMAIL = Regex("""mail|outlook|\.gm$|proton|spark|\.k9""", RegexOption.IGNORE_CASE)

        /** Email apps get stricter handling: only messages from known financial senders are read. */
        fun kindOf(pkg: String) = if (EMAIL.containsMatchIn(pkg)) SourceKind.EMAIL else SourceKind.BANK_OR_WALLET
    }
}
