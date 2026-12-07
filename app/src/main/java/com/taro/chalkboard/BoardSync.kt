package com.taro.chalkboard

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.google.firebase.firestore.Source
import kotlinx.coroutines.tasks.await

/**
 * 到雲端檢查有沒有新黑板；有的話下載、更新桌面小工具、跳通知。
 * 即時推播和 15 分鐘的背景檢查都會呼叫這裡，所以推播失敗時背景檢查會補上。
 */
object BoardSync {
    private const val CHANNEL_ID = "boards"

    /** 回傳 true 代表有新黑板。 */
    suspend fun sync(ctx: Context): Boolean {
        val me = Repo.uid ?: return false
        // 先讀很小的 inboxMeta，只有真的有新的才下載圖片，省流量也省免費額度。
        val meta = Repo.db.collection("inboxMeta").document(me).get(Source.SERVER).await()
        val id = meta.getString("latestId") ?: return false
        if (id == WidgetStore.lastId(ctx) && WidgetStore.imageFile(ctx).exists()) return false
        val doc = Repo.db.collection("inbox").document(me)
            .collection("items").document(id)
            .get(Source.SERVER).await()
        val board = Repo.toBoard(doc) ?: return false
        WidgetStore.save(ctx, board)
        notifyNewBoard(ctx, board.fromName)
        return true
    }

    fun notifyNewBoard(ctx: Context, fromName: String) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return

        NotificationManagerCompat.from(ctx).createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "收到黑板", NotificationManager.IMPORTANCE_DEFAULT)
        )
        val pi = PendingIntent.getActivity(
            ctx, 1,
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val n = NotificationCompat.Builder(ctx, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("${fromName.ifEmpty { "朋友" }} 傳了一張黑板給你")
            .setContentText("已經更新到桌面小工具，點這裡打開看看")
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(ctx).notify(1001, n)
        } catch (e: SecurityException) {
            // 使用者關掉通知權限就算了
        }
    }
}
