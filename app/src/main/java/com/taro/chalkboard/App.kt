package com.taro.chalkboard

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        // 每 15 分鐘到雲端看看有沒有新黑板，更新桌面小工具。
        RefreshWorker.schedule(this)
    }
}
