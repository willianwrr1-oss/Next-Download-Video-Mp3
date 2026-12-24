package com.willian.nextdownload.download

import android.app.Notification
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.ConnectivityManager
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.willian.nextdownload.MainActivity
import com.willian.nextdownload.R
import com.willian.nextdownload.data.Entry
import com.willian.nextdownload.data.History
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.engine.Engine
import com.willian.nextdownload.engine.Http
import com.willian.nextdownload.engine.Kind
import com.willian.nextdownload.engine.Progress
import com.willian.nextdownload.engine.friendlyError
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.io.File

class DownloadService : Service() {
    companion object {
        const val CHANNEL_PROGRESS = "progresso"
        const val CHANNEL_DONE = "concluidos"
        private const val ID_PROGRESS = 1
        private const val ID_DONE = 2
        private const val ACTION_CANCEL = "cancelar"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var working = false
    private var wakeLock: PowerManager.WakeLock? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(ID_PROGRESS, notification("Preparando…", 0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == ACTION_CANCEL) Queue.cancelAll()
        synchronized(this) {
            if (!working) {
                working = true
                wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                    .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nextdownload:fila").apply { acquire(6 * 3600_000L) }
                scope.launch { work() }
            }
        }
        return START_NOT_STICKY
    }

    private fun work() {
        var done = 0
        var failed = 0
        while (true) {
            val job = synchronized(this) {
                val next = Queue.jobs.value.firstOrNull { it.status == Status.QUEUED }
                if (next == null) working = false
                next
            } ?: break
            if (run(job)) done++ else if (Queue.find(job.id)?.status == Status.ERROR) failed++
        }
        synchronized(this) { if (!working) wakeLock?.takeIf { it.isHeld }?.release() }
        if (done + failed > 0) {
            val text = if (failed == 0) "$done arquivo(s) salvo(s)"
            else "$done concluído(s), $failed com erro"
            manager().notify(ID_DONE, NotificationCompat.Builder(this, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notif).setContentTitle("Downloads finalizados").setContentText(text)
                .setContentIntent(openApp()).setAutoCancel(true).build())
        }
        // um novo pedido pode ter chegado enquanto a fila terminava
        synchronized(this) {
            if (!working) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
    }

    private fun run(job: Job): Boolean {
        val dir = File(externalCacheDir ?: cacheDir, "dl/${job.id}")
        fun running() = Queue.find(job.id)?.status == Status.RUNNING
        return try {
            if (Prefs.wifiOnly && (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered) {
                error("Sem Wi-Fi (a opção \"Somente no Wi-Fi\" está ligada).")
            }
            Queue.change(job.id) { it.copy(status = Status.RUNNING, text = "Iniciando…") }
            val progress = Progress()
            var last = 0L
            val file = if (job.kind == Kind.PHOTO) {
                manager().notify(ID_PROGRESS, notification(job.item.title, 0))
                Http.image(job.item, dir, ::running) { p ->
                    Queue.change(job.id) { if (it.status == Status.RUNNING && it.percent != p) it.copy(percent = p, text = "$p%") else it }
                }
            } else Engine.download(this, job.item, job.kind, job.quality, dir, job.id) { p, eta, line ->
                if (!running()) Engine.cancel(job.id)
                progress.feed(p, eta, line)
                val now = System.currentTimeMillis()
                if (now - last > 250 || progress.percent >= 99) {
                    last = now
                    Queue.change(job.id) {
                        if (it.status == Status.RUNNING) it.copy(percent = progress.percent, text = progress.text) else it
                    }
                    manager().notify(ID_PROGRESS, notification(job.item.title, progress.percent))
                }
            }
            if (!running()) return false
            Queue.change(job.id) { it.copy(percent = 99, text = "Salvando…") }
            val uri = MediaSaver.save(this, file, job.kind)
            History.add(Entry(job.item.title, uri.toString(), MediaSaver.mimeOf(file, job.kind), job.label, System.currentTimeMillis()))
            Queue.change(job.id) { it.copy(status = Status.DONE, percent = 100, text = "✔ Concluído") }
            true
        } catch (e: Exception) {
            Queue.change(job.id) {
                if (it.status == Status.CANCELED) it
                else it.copy(status = Status.ERROR, text = "✖ " + friendlyError(e.message))
            }
            false
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun manager() = getSystemService(NotificationManager::class.java)

    private fun openApp(): PendingIntent = PendingIntent.getActivity(
        this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
    )

    private fun notification(title: String, percent: Int): Notification {
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText("$percent%")
            .setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(openApp()).addAction(0, "Cancelar", cancel).build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
