package com.willian.nextdownload.engine

import android.webkit.CookieManager
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** Acesso direto a páginas e imagens. Bloqueante: usar em Dispatchers.IO. */
object Http {
    const val AGENT = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"

    class Page(val url: String, val type: String, val html: String)

    private fun <T> open(address: String, referer: String?, agent: String?, read: (HttpURLConnection, String) -> T): T {
        var url = address
        for (hop in 0..8) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.setRequestProperty("User-Agent", agent ?: AGENT)
                c.setRequestProperty("Accept-Language", "pt-BR,pt;q=0.9,en;q=0.7")
                if (referer != null) c.setRequestProperty("Referer", referer)
                cookies(url)?.let { c.setRequestProperty("Cookie", it) }
                val status = c.responseCode
                if (status in 300..399 && c.getHeaderField("Location") != null) {
                    url = absolute(url, c.getHeaderField("Location")) ?: error("Redirecionamento inválido.")
                    continue
                }
                if (status >= 400) error("HTTP Error $status")
                return read(c, url)
            } finally {
                c.disconnect()
            }
        }
        error("Redirecionamentos demais.")
    }

    /** Cookies que o próprio site gravou no navegador do app. */
    fun cookies(url: String): String? =
        runCatching { CookieManager.getInstance().getCookie(url) }.getOrNull()?.takeIf { it.isNotBlank() }

    private fun InputStream.readLimited(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(32 * 1024)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }

    fun page(url: String): Page = open(url, null, null) { c, final ->
        val type = c.contentType.orEmpty().lowercase()
        if (type.startsWith("image/") || type.startsWith("video/") || type.startsWith("audio/")) Page(final, type, "")
        else {
            val charset = Regex("charset=([\\w-]+)").find(type)?.groupValues?.get(1)
            val bytes = c.inputStream.use { it.readLimited(8 * 1024 * 1024) }
            Page(final, type, String(bytes, runCatching { charset(charset ?: "utf-8") }.getOrDefault(Charsets.UTF_8)))
        }
    }

    class Probe(val kind: String?, val type: String, val size: Long)

    /** Lê só o começo do endereço para saber se é mesmo vídeo. */
    fun probe(url: String, referer: String?, agent: String?): Probe = open(url, referer, agent) { c, _ ->
        val type = c.contentType.orEmpty().lowercase()
        Probe(mediaType(type, c.inputStream.readLimited(1024)), type, c.contentLengthLong)
    }

    /** Baixa uma foto e dá a extensão certa, conferindo se o conteúdo é mesmo uma imagem. */
    fun image(item: VideoItem, dir: File, alive: () -> Boolean, onPercent: (Int) -> Unit): File {
        dir.deleteRecursively()
        dir.mkdirs()
        val temp = File(dir, "foto.part")
        open(item.url, item.referer, item.userAgent) { c, _ ->
            val total = c.contentLengthLong
            var done = 0L
            c.inputStream.use { input ->
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        check(alive()) { "Cancelado" }
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) onPercent((done * 100 / total).toInt().coerceAtMost(99))
                    }
                }
            }
            check(total <= 0 || done >= total) { "Download incompleto." }
        }
        val ext = temp.inputStream().use { imageType(it.readLimited(64)) } ?: error("O site não entregou uma imagem nesse endereço.")
        val file = File(dir, safeName(item.title) + "." + ext)
        check(temp.renameTo(file)) { "Não consegui gravar a foto." }
        return file
    }
}
