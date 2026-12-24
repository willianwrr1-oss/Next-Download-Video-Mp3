package com.willian.nextdownload.engine

import android.content.Context
import com.willian.nextdownload.data.Prefs
import com.yausername.ffmpeg.FFmpeg
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantReadWriteLock
import kotlin.concurrent.thread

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
    fun autoUpdate(context: Context) {
        val stale = System.currentTimeMillis() - Prefs.engineChecked > 24 * 3600_000L
        if (Prefs.autoEngine && stale) runCatching { update(context) }
    }

    /** Usado quando um link falha: devolve true se chegou uma versão nova do motor. */
    fun refresh(context: Context): Boolean {
        if (System.currentTimeMillis() - Prefs.engineChecked < 3600_000L) return false
        return updateNow(context)
    }

    fun update(context: Context): String =
        if (updateNow(context)) "Motor atualizado." else "O motor já está atualizado."

    private fun updateNow(context: Context): Boolean {
        init(context)
        check(lock.writeLock().tryLock()) { "Há um download ou verificação em andamento. Tente depois." }
        try {
            val status = YoutubeDL.getInstance().updateYoutubeDL(context.applicationContext, YoutubeDL.UpdateChannel.STABLE)
            Prefs.engineChecked = System.currentTimeMillis()
            return status == YoutubeDL.UpdateStatus.DONE
        } finally {
            lock.writeLock().unlock()
        }
    }

    private fun <T> using(block: () -> T): T {
        check(lock.readLock().tryLock(90, TimeUnit.SECONDS)) { "O motor ainda está sendo atualizado. Tente de novo em instantes." }
        try {
            return block()
        } finally {
            lock.readLock().unlock()
        }
    }

    fun version(context: Context): String = runCatching {
        YoutubeDL.getInstance().versionName(context.applicationContext)
    }.getOrNull() ?: "versão embutida"

    /** Referência, navegador e cookies que o endereço exige. Devolve o arquivo de cookies, para apagar no fim. */
    private fun identify(context: Context, r: YoutubeDLRequest, item: VideoItem): File? {
        item.referer?.let { r.addOption("--add-header", "Referer:$it") }
        item.userAgent?.let { r.addOption("--user-agent", it) }
        if (!item.cookies) return null
        val text = cookieFile(listOfNotNull(item.url, item.referer).associateWith { Http.cookies(it) }) ?: return null
        // o Android recusa nomes temporários com menos de 3 letras
        val file = File.createTempFile("cookies", ".txt", context.cacheDir)
        file.writeText(text)
        r.addOption("--cookies", file.absolutePath)
        return file
    }

    fun analyze(context: Context, item: VideoItem, processId: String): Listing {
        init(context)
        val request = YoutubeDLRequest(item.url)
        request.addOption("--flat-playlist")
        request.addOption("-J")
        request.addOption("--playlist-end", LIMIT)
        request.addOption("--socket-timeout", 20)
        request.addOption("--retries", 3)
        val cookies = identify(context, request, item)
        try {
            val out = using { YoutubeDL.getInstance().execute(request, processId, null).out }
            val start = out.indexOf('{')
            check(start >= 0) { "Nenhum vídeo encontrado nesse link." }
            val listing = parseListing(toMap(JSONObject(out.substring(start))), item.url)
            check(listing.items.isNotEmpty()) { "Nenhum vídeo encontrado nesse link." }
            return listing.copy(items = listing.items.map {
                it.copy(referer = item.referer, userAgent = item.userAgent, cookies = item.cookies)
            })
        } finally {
            cookies?.delete()
        }
    }

    fun cancel(processId: String) {
        // encerrar o processo pode demorar; não pode travar a tela
        thread { runCatching { YoutubeDL.getInstance().destroyProcessById(processId) } }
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
        if (item.named) {
            r.addOption("--no-playlist")
            r.addOption("-o", dir.absolutePath + "/" + safeName(item.title).replace("%", "%%") + ".%(ext)s")
        } else if (index != null) {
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
        // com vários downloads juntos, menos conexões em cada um para o site não bloquear
        r.addOption("--concurrent-fragments", if (Prefs.parallel > 2) 2 else 4)
        r.addOption("--retries", 5)
        r.addOption("--fragment-retries", 5)
        r.addOption("--socket-timeout", 30)
        val cookies = identify(context, r, item)
        try {
            using { YoutubeDL.getInstance().execute(r, processId) { p: Float, eta: Long, line: String -> onLine(p, eta, line) } }
        } finally {
            cookies?.delete()
        }
        val file = dir.listFiles()
            ?.filter { it.isFile && !it.name.endsWith(".part") && !it.name.endsWith(".ytdl") }
            ?.maxByOrNull { it.length() }
            ?: error("O download terminou sem gerar arquivo.")
        if (file.extension != "unknown_video") return file
        // endereço sem extensão: decide pelo começo do arquivo
        val head = file.inputStream().use { input -> ByteArray(4).also { input.read(it) } }
        val webm = head[0] == 0x1A.toByte() && head[1] == 0x45.toByte()
        val named = File(dir, file.nameWithoutExtension + if (webm) ".webm" else ".mp4")
        return if (file.renameTo(named)) named else file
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
