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
import java.util.concurrent.atomic.AtomicInteger

class DownloadService : Service() {
    companion object {
        const val CHANNEL_PROGRESS = "progresso"
        const val CHANNEL_DONE = "concluidos"
        private const val ID_PROGRESS = 1
        private const val ID_DONE = 2
        private const val ACTION_CANCEL = "cancelar"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val done = AtomicInteger()
    private val failed = AtomicInteger()
    private var wakeLock: PowerManager.WakeLock? = null

    @Volatile
    private var lastStart = 0

    @Volatile
    private var lastNotice = 0L

    private val pool = Pool(
        scope = scope,
        limit = { Prefs.parallel },
        next = { active -> Queue.jobs.value.firstOrNull { it.status == Status.QUEUED && it.id !in active }?.id },
        work = { id ->
            val job = Queue.find(id)
            if (job != null) {
                if (run(job)) done.incrementAndGet()
                else if (Queue.find(id)?.status == Status.ERROR) failed.incrementAndGet()
            }
        },
        idle = { finish() },
    )

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStart = startId
        startForeground(ID_PROGRESS, notification(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        if (intent?.action == ACTION_CANCEL) Queue.cancelAll()
        if (wakeLock?.isHeld != true) {
            wakeLock = (getSystemService(Context.POWER_SERVICE) as PowerManager)
                .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "nextdownload:fila").apply { acquire(6 * 3600_000L) }
        }
        pool.fill()
        return START_NOT_STICKY
    }

    /** A fila esvaziou e nada está em andamento. */
    private fun finish() {
        val ok = done.getAndSet(0)
        val bad = failed.getAndSet(0)
        if (ok + bad > 0) {
            val text = if (bad == 0) "$ok arquivo(s) salvo(s)" else "$ok concluído(s), $bad com erro"
            manager().notify(ID_DONE, NotificationCompat.Builder(this, CHANNEL_DONE)
                .setSmallIcon(R.drawable.ic_notif).setContentTitle("Downloads finalizados").setContentText(text)
                .setContentIntent(openApp()).setAutoCancel(true).build())
        }
        wakeLock?.takeIf { it.isHeld }?.release()
        stopForeground(STOP_FOREGROUND_REMOVE)
        // com o número do último pedido, o Android não encerra se um novo download acabou de chegar
        stopSelf(lastStart)
    }

    private fun run(job: Job): Boolean {
        val dir = File(externalCacheDir ?: cacheDir, "dl/${job.id}")
        fun running() = Queue.find(job.id)?.status == Status.RUNNING
        return try {
            if (Prefs.wifiOnly && (getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).isActiveNetworkMetered) {
                error("Sem Wi-Fi (a opção \"Somente no Wi-Fi\" está ligada).")
            }
            // pode ter sido cancelado entre sair da fila e começar
            Queue.change(job.id) { if (it.status == Status.QUEUED) it.copy(status = Status.RUNNING, text = "Iniciando…") else it }
            if (!running()) return false
            notice(force = true)
            val progress = Progress()
            var last = 0L
            val file = if (job.kind == Kind.PHOTO) {
                Http.image(job.item, dir, ::running) { p ->
                    Queue.change(job.id) { if (it.status == Status.RUNNING && it.percent != p) it.copy(percent = p, text = "$p%") else it }
                    notice()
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
                    notice()
                }
            }
            if (!running()) return false
            Queue.change(job.id) { it.copy(percent = 99, text = "Salvando…") }
            val uri = MediaSaver.save(this, file, job.kind, job.item.folder)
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

    /** O Android descarta avisos em excesso; vários downloads juntos dividem o mesmo ritmo. */
    private fun notice(force: Boolean = false) {
        val now = System.currentTimeMillis()
        if (!force && now - lastNotice < 500) return
        lastNotice = now
        manager().notify(ID_PROGRESS, notification())
    }

    private fun notification(): Notification {
        val cancel = PendingIntent.getService(
            this, 1, Intent(this, DownloadService::class.java).setAction(ACTION_CANCEL), PendingIntent.FLAG_IMMUTABLE,
        )
        val running = Queue.jobs.value.filter { it.status == Status.RUNNING }
        val waiting = Queue.jobs.value.count { it.status == Status.QUEUED }
        val percent = if (running.isEmpty()) 0 else running.sumOf { it.percent } / running.size
        val title = when (running.size) {
            0 -> "Preparando…"
            1 -> running.first().item.title
            else -> "Baixando ${running.size} arquivos"
        }
        val text = "$percent%" + if (waiting > 0) " · $waiting na fila" else ""
        return NotificationCompat.Builder(this, CHANNEL_PROGRESS)
            .setSmallIcon(R.drawable.ic_notif).setContentTitle(title).setContentText(text)
            .setProgress(100, percent, percent == 0).setOngoing(true).setOnlyAlertOnce(true)
            .setContentIntent(openApp()).addAction(0, "Cancelar", cancel).build()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}
