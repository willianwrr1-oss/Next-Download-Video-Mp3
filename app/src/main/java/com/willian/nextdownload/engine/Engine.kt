package com.willian.nextdownload.engine

import android.content.Context
import com.willian.nextdownload.data.Prefs
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.locks.ReentrantReadWriteLock

/** Todas as chamadas aqui bloqueiam: usar em Dispatchers.IO. */
object Engine {
    private var ready = false
    private val lock = ReentrantReadWriteLock()

    @Synchronized
    fun init(context: Context) {
        if (ready) return
        YoutubeDL.getInstance().init(context.applicationContext)
        FFmpeg.getInstance().init(context.applicationContext)
        ready = true
    }

    /** Atualiza o yt-dlp no máximo uma vez por dia. Falha de rede não impede o uso. */
    @Synchronized
    fun autoUpdate(context: Context) {
        init(context)
        val stale = System.currentTimeMillis() - Prefs.engineChecked > 24 * 3600_000L
        if (Prefs.autoEngine && stale) runCatching { update(context) }
    }

    fun update(context: Context): String {
        init(context)
        check(lock.writeLock().tryLock()) { "Há um download ou verificação em andamento. Tente depois." }
        try {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            Prefs.engineChecked = System.currentTimeMillis()
            return if (status == YoutubeDL.UpdateStatus.DONE) "Motor atualizado." else "O motor já está atualizado."
        } finally {
            lock.writeLock().unlock()
        }
    }

    fun version(context: Context): String = runCatching {
        YoutubeDL.getInstance().versionName(context.applicationContext)
    }.getOrNull() ?: "versão embutida"

    fun analyze(context: Context, url: String, processId: String): Listing {
        init(context)
        val request = YoutubeDLRequest(url)
        request.addOption("--flat-playlist")
        request.addOption("-J")
        request.addOption("--playlist-end", LIMIT)
        request.addOption("--socket-timeout", 30)
        lock.readLock().lock()
        try {
            val out = YoutubeDL.getInstance().execute(request, processId, null).out
            val listing = parseListing(toMap(JSONObject(out.substring(out.indexOf('{')))), url)
            check(listing.items.isNotEmpty()) { "Nenhum vídeo encontrado nesse link." }
            return listing
        } finally {
            lock.readLock().unlock()
        }
    }

    fun cancel(processId: String) {
        runCatching { YoutubeDL.getInstance().destroyProcessById(processId) }
    }

    /** Baixa para uma pasta temporária e devolve o arquivo final. */
    fun download(
        context: Context, item: VideoItem, kind: Kind, quality: String, dir: File, processId: String,
        onLine: (Float, Long, String) -> Unit,
    ): File {
        init(context)
        dir.deleteRecursively()
        dir.mkdirs()
        val r = YoutubeDLRequest(item.url)
        val index = item.index
        if (kind == Kind.AUDIO) {
            if (quality == "m4a") {
                r.addOption("-f", "ba[ext=m4a]/bestaudio/best")
                r.addOption("-x")
                r.addOption("--audio-format", "m4a")
            } else {
                r.addOption("-f", "bestaudio/best")
                r.addOption("-x")
                r.addOption("--audio-format", "mp3")
                r.addOption("--audio-quality", "${quality}K")
            }
            r.addOption("--embed-metadata")
        } else {
            r.addOption("-f", formatSelector(quality))
            r.addOption("-S", "res,vcodec:h264,acodec:m4a")
            r.addOption("--merge-output-format", "mp4")
        }
        if (index != null) {
            r.addOption("--yes-playlist")
            r.addOption("--playlist-items", index)
            r.addOption("-o", dir.absolutePath + "/%(title).130B (%(playlist_index)s).%(ext)s")
        } else {
            r.addOption("--no-playlist")
            r.addOption("-o", dir.absolutePath + "/%(title).150B.%(ext)s")
        }
        r.addOption("--windows-filenames")
        r.addOption("--no-mtime")
        r.addOption("--newline")
        r.addOption("--concurrent-fragments", 4)
        r.addOption("--retries", 5)
        r.addOption("--fragment-retries", 5)
        r.addOption("--socket-timeout", 30)
        lock.readLock().lock()
        try {
            YoutubeDL.getInstance().execute(r, processId) { p: Float, eta: Long, line: String -> onLine(p, eta, line) }
        } finally {
            lock.readLock().unlock()
        }
        return dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: error("O download terminou sem gerar arquivo.")
    }

    private fun toMap(o: JSONObject): Map<String, Any?> =
        o.keys().asSequence().associateWith { value(o.get(it)) }

    private fun value(v: Any?): Any? = when (v) {
        is JSONObject -> toMap(v)
        is JSONArray -> (0 until v.length()).map { value(v.get(it)) }
        JSONObject.NULL -> null
        else -> v
    }
}
