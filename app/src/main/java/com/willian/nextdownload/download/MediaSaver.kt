package com.willian.nextdownload.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.documentfile.provider.DocumentFile
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.engine.Kind
import java.io.File

object MediaSaver {
    const val FOLDER = "Next Download"

    fun mimeOf(file: File, kind: Kind): String = when (file.extension.lowercase()) {
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "webm" -> if (kind == Kind.AUDIO) "audio/webm" else "video/webm"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: if (kind == Kind.AUDIO) "audio/mpeg" else "video/mp4"
    }

    fun describe(): String = when (Prefs.dest) {
        "downloads" -> "Downloads/$FOLDER"
        "custom" -> "pasta escolhida"
        else -> "Movies e Music"
    }

    fun save(context: Context, file: File, kind: Kind): Uri {
        val mime = mimeOf(file, kind)
        val resolver = context.contentResolver
        if (Prefs.dest == "custom") {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(Prefs.treeUri))
            check(tree != null && tree.canWrite()) { "Sem acesso à pasta escolhida. Selecione de novo no Menu." }
            val doc = tree.createFile(mime, file.name) ?: error("Não consegui criar o arquivo na pasta escolhida.")
            resolver.openOutputStream(doc.uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            return doc.uri
        }
        val (collection, base) = when {
            Prefs.dest == "downloads" ->
                MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
            kind == Kind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/$FOLDER")
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = resolver.insert(collection, values) ?: error("Não consegui criar o arquivo no aparelho.")
        try {
            resolver.openOutputStream(uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
        } catch (e: Exception) {
            resolver.delete(uri, null, null)
            throw e
        }
        resolver.update(uri, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }, null, null)
        return uri
    }
}
