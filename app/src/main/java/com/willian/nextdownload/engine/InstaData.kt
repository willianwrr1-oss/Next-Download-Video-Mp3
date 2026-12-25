package com.willian.nextdownload.engine

import org.json.JSONArray
import org.json.JSONObject
import java.text.Normalizer
import java.time.Instant
import java.time.ZoneId
import java.util.Base64

/** Dados do Instagram já separados. Sem dependência da tela nem do navegador. */

data class InstaMedia(val id: String, val image: String, val thumb: String, val video: String?, val isVideo: Boolean, val duration: Int)

data class InstaPost(
    val code: String,
    val user: String,
    val caption: String,
    val time: Long,
    val reel: Boolean,
    /** Quantas fotos e vídeos o post tem; pode ser mais do que já foi carregado. */
    val count: Int,
    val media: List<InstaMedia>,
    /** Miniatura vista na tela, enquanto a foto ou o vídeo de verdade não foi carregado. */
    val cover: String = "",
    /** Lido só do que estava desenhado: pode haver mais fotos no post. */
    val partial: Boolean = false,
) {
    val thumb: String get() = media.firstOrNull()?.thumb?.ifEmpty { null } ?: cover
    val hasVideo: Boolean get() = reel || media.any { it.isVideo }
    val hasPhoto: Boolean get() = !reel && (media.any { !it.isVideo } || media.isEmpty())
    val complete: Boolean get() = media.size >= count && media.all { !it.isVideo || !it.video.isNullOrEmpty() }

    /** Cada foto ou vídeo do carrossel como um item próprio. */
    fun pieces(): List<InstaPost> =
        if (media.size < 2) listOf(this) else media.mapIndexed { i, m -> copy(code = "$code#${i + 1}", reel = false, count = 1, media = listOf(m)) }
}

data class InstaFolder(val id: String, val title: String, val cover: String, val items: List<InstaPost>)

sealed interface InstaLink {
    data class Profile(val user: String, val reels: Boolean = false) : InstaLink
    /** [index] é a foto apontada pelo link (img_index), começando em 1; 0 quando não há. */
    data class Post(val code: String, val index: Int = 0) : InstaLink
    data class Stories(val user: String) : InstaLink
    data class Highlight(val id: String) : InstaLink
    /** Link curto de compartilhamento: só a página sabe para onde ele vai. */
    data class Share(val url: String) : InstaLink
}

private val reserved = setOf("p", "reel", "reels", "tv", "stories", "explore", "accounts", "direct", "s", "share", "about", "legal", "challenge", "api")
private val userName = Regex("""[A-Za-z0-9._]{1,30}""")

fun parseInsta(url: String): InstaLink? {
    val host = url.substringAfter("://").substringBefore('/').substringBefore('?').lowercase()
    if (host != "instagram.com" && !host.endsWith(".instagram.com")) return null
    val parts = url.substringAfter("://").substringAfter('/', "").substringBefore('?').substringBefore('#').split('/').filter { it.isNotEmpty() }
    val first = parts.getOrNull(0) ?: return null
    val second = parts.getOrNull(1)
    val index = Regex("""[?&]img_index=(\d{1,2})""").find(url)?.groupValues?.get(1)?.toInt() ?: 0
    return when {
        first == "share" -> InstaLink.Share(url)
        first in setOf("p", "reel", "reels", "tv") -> second?.takeIf { it != "audio" }?.let { InstaLink.Post(it, index) }
        first == "stories" && second == "highlights" -> parts.getOrNull(2)?.let { InstaLink.Highlight(it) }
        first == "stories" -> second?.let { InstaLink.Stories(it) }
        first == "s" -> second?.let { s ->
            runCatching { String(Base64.getUrlDecoder().decode(s.trimEnd('='))) }.getOrNull()?.removePrefix("highlight:")
                ?.takeIf { id -> id.isNotEmpty() && id.all(Char::isDigit) }?.let { InstaLink.Highlight(it) }
        }
        first in reserved || !userName.matches(first) -> null
        second in setOf("p", "reel", "tv") -> parts.getOrNull(2)?.let { InstaLink.Post(it, index) }
        else -> InstaLink.Profile(first.lowercase(), second == "reels")
    }
}

/** Aceita link, @usuario ou só o nome da página. */
fun parseInstaText(text: String): InstaLink? {
    val t = text.trim()
    val name = t.removePrefix("@")
    if (userName.matches(name) && (t.startsWith("@") || !name.contains(".com"))) return InstaLink.Profile(name.lowercase())
    return extractUrl(t)?.let(::parseInsta)
}

class InstaUser(val user: String, val pk: String, val closed: Boolean, val total: Int = 0)
class InstaRecord(val path: String, val post: InstaPost? = null, val pk: String = "", val coauthors: List<String> = emptyList(), val folder: InstaFolder? = null, val folderUser: String = "", val user: InstaUser? = null)
class InstaBatch(val path: String, val ready: Boolean, val limited: Boolean, val records: List<InstaRecord>)

private fun <T> JSONArray?.list(read: (JSONObject) -> T): List<T> = if (this == null) emptyList() else (0 until length()).map { read(getJSONObject(it)) }

private fun readPost(o: JSONObject) = InstaPost(
    code = o.getString("code"), user = o.optString("user"), caption = o.optString("c"), time = o.optLong("t"),
    reel = o.optBoolean("r"), count = o.optInt("n", 1),
    media = o.optJSONArray("m").list { m ->
        InstaMedia(m.optString("i"), m.optString("u"), m.optString("t").ifEmpty { m.optString("u") }, m.optString("v").ifEmpty { null }, m.optBoolean("s"), m.optInt("d"))
    },
    cover = o.optString("th"), partial = o.optBoolean("x"),
)

fun readBatch(json: String): InstaBatch {
    val o = JSONObject(json)
    return InstaBatch(o.optString("path"), o.optBoolean("ready"), o.optBoolean("limited"), o.optJSONArray("records").list { r ->
        val path = r.optString("p")
        when (r.optString("k")) {
            "user" -> InstaRecord(path, user = InstaUser(r.optString("user").lowercase(), r.optString("pk"), r.optBoolean("priv"), r.optInt("total")))
            "folder" -> InstaRecord(path, folder = InstaFolder(r.optString("id"), r.optString("title"), r.optString("cover"), r.optJSONArray("items").list(::readPost)), folderUser = r.optString("user").lowercase())
            else -> {
                val co = r.optJSONArray("co")
                InstaRecord(path, post = readPost(r), pk = r.optString("pk"), coauthors = if (co == null) emptyList() else (0 until co.length()).map { co.getString(it).lowercase() })
            }
        }
    })
}

/** Junta o que já se sabia do post com o que chegou agora, ficando com a parte mais completa de cada um. */
fun InstaPost.plus(o: InstaPost): InstaPost {
    fun weight(p: InstaPost) = p.media.size * 2 + p.media.count { !it.video.isNullOrEmpty() }
    return copy(
        user = user.ifEmpty { o.user }, caption = caption.ifEmpty { o.caption }, time = maxOf(time, o.time), reel = reel || o.reel,
        count = maxOf(count, o.count), media = if (partial != o.partial && media.size == o.media.size) { if (partial) o.media else media } else if (weight(o) >= weight(this)) o.media else media, cover = cover.ifEmpty { o.cover },
        partial = partial && o.partial,
    )
}

private fun plain(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(Regex("""\p{Mn}+"""), "").lowercase()

/** Todas as palavras precisam aparecer, sem ligar para acentos ou maiúsculas. */
fun matches(text: String, search: String): Boolean {
    val t = plain(text)
    return plain(search).split(' ').filter { it.isNotEmpty() }.all { it in t }
}

/** Nome do arquivo a partir da legenda, para achar a receita depois. */
fun instaName(p: InstaPost, user: String): String {
    val line = p.caption.lineSequence().map { it.replace(Regex("""[#@]\S+"""), " ").replace(Regex("""[^\p{L}\p{N} ,.!?()%/&+-]"""), " ").replace(Regex("""\s+"""), " ").trim() }
        .firstOrNull { l -> l.count(Char::isLetter) >= 3 }
    val day = if (p.time > 0) Instant.ofEpochSecond(p.time).atZone(ZoneId.systemDefault()).toLocalDate().toString() else ""
    val piece = p.code.substringAfter('#', "")
    val base = safeName(line ?: day.ifEmpty { p.code.substringBefore('#') }, 80)
    return "$user - $base" + if (piece.isEmpty()) "" else " ($piece)"
}
