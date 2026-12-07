package com.taro.chalkboard

import android.content.Context
import java.io.File

/** 把最新一張黑板存在手機裡，桌面小工具從這裡讀。 */
object WidgetStore {
    private const val PREFS = "widget"

    fun imageFile(ctx: Context) = File(ctx.filesDir, "latest_board.img")

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    fun lastId(ctx: Context): String? = prefs(ctx).getString("id", null)
    fun fromName(ctx: Context): String = prefs(ctx).getString("from", "") ?: ""
    fun time(ctx: Context): Long = prefs(ctx).getLong("time", 0L)

    @Synchronized
    fun save(ctx: Context, board: Repo.Board) {
        val file = imageFile(ctx)
        if (lastId(ctx) == board.id && file.exists()) return
        val tmp = File(ctx.filesDir, "latest_board.tmp")
        tmp.writeBytes(board.image)
        tmp.renameTo(file)
        prefs(ctx).edit()
            .putString("id", board.id)
            .putString("from", board.fromName)
            .putLong("time", board.createdAt?.time ?: System.currentTimeMillis())
            .apply()
        BoardWidget.updateAll(ctx)
    }

    fun clear(ctx: Context) {
        imageFile(ctx).delete()
        prefs(ctx).edit().clear().apply()
        BoardWidget.updateAll(ctx)
    }
}
