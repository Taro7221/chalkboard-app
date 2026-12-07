package com.taro.chalkboard

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout

/** 收到雲端函式送來的即時推播：馬上下載新黑板、更新小工具、跳通知。 */
class PushService : FirebaseMessagingService() {

    override fun onMessageReceived(message: RemoteMessage) {
        // 這個方法本來就在背景執行緒，可以直接等網路回來（系統大約給 10~20 秒）。
        try {
            runBlocking { withTimeout(15_000) { BoardSync.sync(applicationContext) } }
        } catch (e: Exception) {
            RefreshWorker.runSoon(applicationContext)
        }
    }

    override fun onNewToken(token: String) {
        runBlocking {
            try {
                Repo.saveFcmToken(token)
            } catch (e: Exception) {
                // 下次打開 App 會再存一次
            }
        }
    }
}
