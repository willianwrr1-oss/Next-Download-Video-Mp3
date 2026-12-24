package com.willian.nextdownload.update

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import com.willian.nextdownload.BuildConfig
import com.willian.nextdownload.data.Prefs
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.util.Calendar

data class Release(val name: String, val code: Long, val date: String, val notes: String, val url: String, val size: Long)

object Updater {
    private const val API = "https://api.github.com/repos/willianwrr1-oss/Next-Download-Video-Mp3/releases/latest"
    private const val APK = "NextDownload.apk"

    @Volatile
    private var downloading = false

    fun cleanup(context: Context) {
        if (!downloading) File(context.cacheDir, "update").listFiles()?.forEach { it.delete() }
    }

    /** Versão encontrada na última busca, se for mais nova que a instalada. */
    fun found(): Release? = runCatching {
        val o = JSONObject(Prefs.updFound)
        Release(o.getString("name"), o.getLong("code"), o.getString("date"), o.getString("notes"),
            o.getString("url"), o.getLong("size"))
    }.getOrNull()?.takeIf { it.code > BuildConfig.VERSION_CODE }

    fun hasBadge(): Boolean = found()?.let { it.code != Prefs.updIgnored } ?: false

    fun isDue(): Boolean {
        val now = System.currentTimeMillis()
        val slot = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, Prefs.updHour); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0)
            if (timeInMillis > now) add(Calendar.DAY_OF_MONTH, -1)
        }.timeInMillis
        return when (Prefs.updFreq) {
            "open" -> true
            "daily" -> Prefs.updLast < slot
            "weekly" -> Prefs.updLast < slot - 6 * 86_400_000L
            else -> false
        }
    }

    /** Bloqueante. Lança exceção com mensagem pronta para a tela. */
    fun check(): Release? {
        val c = URL(API).openConnection() as HttpURLConnection
        c.connectTimeout = 15000
        c.readTimeout = 20000
        c.setRequestProperty("Accept", "application/vnd.github+json")
        c.setRequestProperty("User-Agent", "NextDownload")
        val body = try {
            when (val status = c.responseCode) {
                200 -> c.inputStream.bufferedReader().readText()
                404 -> error("Nenhuma versão publicada ainda (ou o repositório é privado).")
                403, 429 -> error("O GitHub limitou as consultas. Tente daqui a alguns minutos.")
                else -> error("O GitHub respondeu com erro $status.")
            }
        } catch (e: java.io.IOException) {
            error("Sem conexão com o GitHub.")
        } finally {
            c.disconnect()
        }
        val o = JSONObject(body)
        val tag = o.getString("tag_name")
        val code = tag.substringAfterLast('-').toLongOrNull() ?: error("Tag de versão inesperada: $tag")
        val assets = o.getJSONArray("assets")
        val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
            .firstOrNull { it.getString("name").endsWith(".apk") } ?: error("A versão publicada não tem APK.")
        val release = JSONObject()
            .put("name", tag.removePrefix("v").substringBeforeLast('-'))
            .put("code", code)
            .put("date", o.optString("published_at").take(10).split("-").reversed().joinToString("/"))
            .put("notes", o.optString("body").lines().filterNot { it.startsWith("versionCode") }.joinToString("\n").trim())
            .put("url", apk.getString("browser_download_url"))
            .put("size", apk.getLong("size"))
        Prefs.updFound = release.toString()
        Prefs.updLast = System.currentTimeMillis()
        return found()
    }

    /** Devolve false se faltar a permissão de instalar (abre a tela do Android para ativar). */
    fun install(context: Context, release: Release, onProgress: (Int) -> Unit): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        cleanup(context)
        downloading = true
        try {
            val dir = File(context.cacheDir, "update").apply { mkdirs() }
            val file = File(dir, APK)
            var url = URL(release.url)
            var connection: HttpURLConnection? = null
            for (hop in 0..5) {
                check(url.protocol == "https") { "Endereço sem https." }
                val c = url.openConnection() as HttpURLConnection
                c.instanceFollowRedirects = false
                c.connectTimeout = 15000
                c.readTimeout = 30000
                c.setRequestProperty("User-Agent", "NextDownload")
                val status = c.responseCode
                if (status in 300..399) {
                    url = URL(url, c.getHeaderField("Location"))
                    c.disconnect()
                } else {
                    check(status == 200) { "Falha no download (HTTP $status)." }
                    connection = c
                    break
                }
            }
            val source = connection ?: error("Redirecionamentos demais.")
            val total = if (release.size > 0) release.size else source.contentLengthLong
            var done = 0L
            source.inputStream.use { input ->
                file.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buffer)
                        if (n < 0) break
                        out.write(buffer, 0, n)
                        done += n
                        if (total > 0) onProgress((done * 100 / total).toInt())
                    }
                }
            }
            check(file.length() > 1_000_000 && (release.size <= 0 || file.length() == release.size)) { "Download incompleto." }
            val info = context.packageManager.getPackageArchiveInfo(file.absolutePath, 0)
            check(info?.packageName == context.packageName) { "O arquivo baixado não é este aplicativo." }
            val uri = FileProvider.getUriForFile(context, context.packageName + ".updates", file)
            context.startActivity(
                Intent(Intent.ACTION_VIEW)
                    .setDataAndType(uri, "application/vnd.android.package-archive")
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return true
        } finally {
            downloading = false
        }
    }
}
