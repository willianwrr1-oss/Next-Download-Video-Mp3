package com.willian.nextdownload

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.data.SavedPages
import com.willian.nextdownload.download.DownloadService
import com.willian.nextdownload.update.Updater
import java.io.File

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        SavedPages.init(this)
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(DownloadService.CHANNEL_PROGRESS, "Progresso dos downloads", NotificationManager.IMPORTANCE_LOW)
        )
        manager.createNotificationChannel(
            NotificationChannel(DownloadService.CHANNEL_DONE, "Downloads finalizados", NotificationManager.IMPORTANCE_DEFAULT)
        )
        Updater.cleanup(this)
        File(externalCacheDir ?: cacheDir, "dl").deleteRecursively()
    }
}
