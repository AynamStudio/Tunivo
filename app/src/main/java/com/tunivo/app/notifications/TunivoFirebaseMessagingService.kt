package com.tunivo.app.notifications

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.tunivo.app.TunivoApplication
import com.tunivo.app.update.PushMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Push is a nudge, never a policy. A message only makes the app ask the backend for the real update decision;
 * download addresses, checksums and lock decisions in a payload are ignored. If push is unavailable or blocked,
 * the app still checks on launch, when it returns to the front, and in the background.
 */
class TunivoFirebaseMessagingService : FirebaseMessagingService() {
    private val container get() = (application as TunivoApplication).container

    override fun onNewToken(token: String) {
        container.updateManager.onNewPushToken(token)
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val push = PushMessage.parse(message.data, message.notification?.title, message.notification?.body) ?: return
        runBlocking { withTimeoutOrNull(HANDLE_BUDGET_MS) { container.updateManager.onPush(push) } }
    }

    private companion object {
        const val HANDLE_BUDGET_MS = 15_000L
    }
}
