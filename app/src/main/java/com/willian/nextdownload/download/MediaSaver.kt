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
        "jpg", "jpeg" -> "image/jpeg"
        "png" -> "image/png"
        "gif" -> "image/gif"
        "webp" -> "image/webp"
        "avif" -> "image/avif"
        "heic" -> "image/heic"
        "bmp" -> "image/bmp"
        "mp3" -> "audio/mpeg"
        "m4a" -> "audio/mp4"
        "mp4" -> "video/mp4"
        "webm" -> if (kind == Kind.AUDIO) "audio/webm" else "video/webm"
        else -> MimeTypeMap.getSingleton().getMimeTypeFromExtension(file.extension.lowercase())
            ?: if (kind == Kind.AUDIO) "audio/mpeg" else "video/mp4"
    }

    private fun folderName(tree: String): String =
        Uri.parse(tree).lastPathSegment?.substringAfter(':')?.ifBlank { null } ?: "pasta escolhida"

    fun describe(): String = when (Prefs.dest) {
        "downloads" -> "Downloads/$FOLDER"
        "custom" -> folderName(Prefs.treeUri)
        else -> "Movies e Music"
    }

    fun describePhotos(): String = when (Prefs.photoDest) {
        "downloads" -> "Downloads/$FOLDER"
        "custom" -> folderName(Prefs.photoTree)
        else -> "Pictures/$FOLDER"
    }

    fun save(context: Context, file: File, kind: Kind, folder: String = ""): Uri {
        val mime = mimeOf(file, kind)
        val resolver = context.contentResolver
        val photo = kind == Kind.PHOTO
        val dest = if (photo) Prefs.photoDest else Prefs.dest
        if (dest == "custom") {
            val tree = DocumentFile.fromTreeUri(context, Uri.parse(if (photo) Prefs.photoTree else Prefs.treeUri))
            check(tree != null && tree.canWrite()) { "Sem acesso à pasta escolhida. Escolha a pasta de novo." }
            // cria só as subpastas que ainda não existem
            val target = synchronized(this) {
                folder.split('/').filter { it.isNotEmpty() }.fold(tree) { dir, name ->
                    dir.findFile(name)?.takeIf { it.isDirectory } ?: dir.createDirectory(name) ?: dir
                }
            }
            val doc = target.createFile(mime, file.name) ?: error("Não consegui criar o arquivo na pasta escolhida.")
            resolver.openOutputStream(doc.uri)!!.use { out -> file.inputStream().use { it.copyTo(out) } }
            return doc.uri
        }
        val (collection, base) = when {
            dest == "downloads" ->
                MediaStore.Downloads.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_DOWNLOADS
            photo -> MediaStore.Images.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_PICTURES
            kind == Kind.AUDIO -> MediaStore.Audio.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MUSIC
            else -> MediaStore.Video.Media.EXTERNAL_CONTENT_URI to Environment.DIRECTORY_MOVIES
        }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, file.name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            put(MediaStore.MediaColumns.RELATIVE_PATH, "$base/$FOLDER" + if (folder.isEmpty()) "" else "/$folder")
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
