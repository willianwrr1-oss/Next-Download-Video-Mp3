package com.willian.nextdownload.engine

import java.net.URI
import java.net.URLDecoder

/** Leitura do HTML de uma página qualquer: vídeos, players embutidos e fotos. Sem dependência do Android. */

data class Photo(val url: String, val thumb: String, val width: Int = 0, val height: Int = 0) {
    /** Ícones e botões. Tamanho desconhecido não conta como pequeno. */
    val small: Boolean get() = width in 1..199 && height in 1..199
}

private val I = RegexOption.IGNORE_CASE
private val mediaExt = Regex("""\.(m3u8|mpd|mp4|m4v|webm|mov|mkv|mp3|m4a|ogg|flv)$""", I)
private val imageExt = Regex("""\.(jpe?g|png|webp|gif|avif|heic|bmp)$""", I)
private val metaTag = Regex("""<meta\b[^>]*>""", I)
private val imgTag = Regex("""<(?:img|amp-img)\b[^>]*>""", I)
private val sourceTag = Regex("""<source\b[^>]*>""", I)
private val iframeTag = Regex("""<(?:iframe|embed)\b[^>]*>""", I)
private val linkedImage = Regex("""<a\b[^>]*>\s*(?:<picture[^>]*>\s*)?(?:<source\b[^>]*>\s*)*<img\b[^>]*>""", I)
private val anchorTag = Regex("""<a\b[^>]*>""", I)
private val attribute = Regex("""([\w:-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s"'>]+))""")
private val looseMedia = Regex("""(?:https?:)?//[^\s"'<>\\()]+?\.(?:m3u8|mpd|mp4|m4v|webm|mov|mp3|m4a)(?:\?[^\s"'<>\\()]*)?(?=["'<>\s\\()]|$)""", I)
private val quotedMedia = Regex("""["']([^"'\s<>]+\.(?:m3u8|mpd|mp4|webm)(?:\?[^"'\s<>]*)?)["']""", I)
private val cssImage = Regex("""background(?:-image)?\s*:[^;"'}]*url\(\s*(?:&quot;|["'])?([^"')&]+)""", I)

fun unescapeHtml(s: String): String = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'")
    .replace("&#x27;", "'").replace("&lt;", "<").replace("&gt;", ">").trim()

private fun unescapeScript(s: String): String =
    s.replace("\\/", "/").replace("\\u002F", "/", true).replace("\\u0026", "&", true).replace("&amp;", "&")

private fun attrs(tag: String): Map<String, String> = attribute.findAll(tag).associate { m ->
    m.groupValues[1].lowercase() to unescapeHtml(m.groupValues[2] + m.groupValues[3] + m.groupValues[4])
}

fun absolute(base: String, link: String): String? {
    val clean = link.trim().replace(" ", "%20").replace("|", "%7C")
    if (clean.isEmpty() || clean.startsWith("data:") || clean.startsWith("blob:") || clean.startsWith("javascript:")) return null
    if (clean.startsWith("http://") || clean.startsWith("https://")) return clean
    if (clean.startsWith("//")) return base.substringBefore(":") + ":" + clean
    return runCatching { URI(base.replace(" ", "%20").replace("|", "%7C")).resolve(clean).toString() }.getOrNull()
        ?.takeIf { it.startsWith("http") }
}

private fun path(url: String) = url.substringBefore('#').substringBefore('?')

/** Arquivo ou lista de reprodução que o motor sabe baixar. Pedaços soltos (.ts, .m4s) ficam de fora. */
fun isMedia(url: String): Boolean = url.startsWith("http") && mediaExt.containsMatchIn(path(url)) && "googlevideo.com" !in url

private val segment = Regex("""\.(ts|m4s|aac|vtt|srt|key|js|css|json|html?|woff2?|jpe?g|png|webp|gif|avif|svg|ico)$""", I)

/** Suspeita pelo pedido do navegador: quem pede um trecho (Range) quase sempre está tocando mídia. */
fun mayBeMedia(url: String, range: Boolean): Boolean = url.startsWith("http") && "googlevideo.com" !in url &&
    !segment.containsMatchIn(path(url)) && (range || url.contains("m3u8", true) || url.contains("mpegurl", true) || isMedia(url))

/** Ordem de confiança: lista principal, lista simples, o que está tocando, arquivos pedidos e endereços só citados em textos. */
fun rankMedia(hooked: List<Pair<String, String>>, playing: List<String>, requested: List<String>, listed: List<String>): List<String> {
    val rank = LinkedHashMap<String, Int>()
    fun put(u: String, r: Int) {
        if (u.startsWith("http") && "googlevideo.com" !in u) rank[u] = minOf(r, rank[u] ?: 9)
    }
    hooked.forEach { (u, k) -> put(u, when (k) { "m" -> 0; "l" -> 1; "v" -> 2; else -> 4 }) }
    playing.forEach { put(it, 2) }
    requested.forEach { put(it, 3) }
    listed.filter(::isMedia).forEach { put(it, 4) }
    rank.keys.filter { it.contains("m3u8", true) || path(it).endsWith(".mpd", true) }.forEach { put(it, 1) }
    return rank.entries.sortedBy { it.value }.map { it.key }
}

/** O que o começo do arquivo revela: "list" (HLS/DASH), "file" (vídeo ou áudio) ou null. */
fun mediaType(type: String, head: ByteArray): String? {
    val start = String(head, Charsets.ISO_8859_1)
    fun at(i: Int, s: String) = start.startsWith(s, i)
    return when {
        start.trimStart('\u00EF', '\u00BB', '\u00BF', ' ', '\n', '\r').startsWith("#EXTM3U") || "mpegurl" in type || "dash+xml" in type || "<MPD" in start -> "list"
        at(0, "<!") || at(0, "<html") || at(0, "{") || at(0, "[") -> null
        at(4, "ftyp") && imageType(head) == null -> "file"
        at(0, "\u001AEß£") || at(0, "ID3") || at(0, "OggS") || at(0, "FLV") -> "file"
        type.startsWith("video/mp2t") -> null
        type.startsWith("video/") || type.startsWith("audio/") -> "file"
        else -> null
    }
}

fun isImage(url: String): Boolean = url.startsWith("http") && imageExt.containsMatchIn(path(url))

fun pageTitle(html: String): String {
    val og = metaContent(html, "og:title") ?: metaContent(html, "twitter:title")
    return og ?: Regex("""<title[^>]*>([^<]*)""", I).find(html)?.groupValues?.get(1)?.let(::unescapeHtml).orEmpty()
}

fun metaContent(html: String, vararg names: String): String? = metaTag.findAll(html).map { attrs(it.value) }
    .firstOrNull { (it["property"] ?: it["name"] ?: it["itemprop"])?.lowercase() in names && !it["content"].isNullOrBlank() }
    ?.get("content")

/** Listas (m3u8/mpd) primeiro: costumam ter todas as qualidades. */
fun orderMedia(urls: Collection<String>): List<String> = urls.filter(::isMedia).distinct().sortedBy {
    val p = path(it).lowercase()
    if (p.endsWith(".m3u8") || p.endsWith(".mpd")) 0 else if (p.endsWith(".mp3") || p.endsWith(".m4a") || p.endsWith(".ogg")) 2 else 1
}

fun findMedia(html: String, base: String): List<String> {
    val text = unescapeScript(html)
    val out = LinkedHashSet<String>()
    listOf("og:video:secure_url", "og:video:url", "og:video", "twitter:player:stream", "contenturl").forEach { n ->
        metaContent(html, n)?.let { absolute(base, it) }?.let(out::add)
    }
    Regex("""<(?:video|audio|source)\b[^>]*>""", I).findAll(html).forEach { t ->
        val a = attrs(t.value)
        listOf("src", "data-src", "data-hls", "data-video").mapNotNull { a[it] }.forEach { v -> absolute(base, v)?.let(out::add) }
    }
    looseMedia.findAll(text).forEach { m -> absolute(base, m.value)?.let(out::add) }
    quotedMedia.findAll(text).forEach { m -> absolute(base, m.groupValues[1])?.let(out::add) }
    return orderMedia(out)
}

/** Players de outros sites dentro da página (YouTube, Vimeo, etc.). */
fun findEmbeds(html: String, base: String): List<String> = iframeTag.findAll(html).mapNotNull { t ->
    val a = attrs(t.value)
    (a["src"] ?: a["data-src"] ?: a["data-lazy-src"])?.let { absolute(base, it) }
}.filter { u ->
    val low = u.lowercase()
    listOf("youtube", "youtu.be", "vimeo", "dailymotion", "player", "embed", "video", "stream").any { it in low } &&
        listOf("googletagmanager", "doubleclick", "/ads", "recaptcha", "facebook.com/plugins/like").none { it in low }
}.distinct().take(5).toList()

private fun bestOf(srcset: String): Pair<String, Int>? = srcset.split(Regex(""",\s+|,(?=https?:|//)""")).mapNotNull { part ->
    val p = part.trim().split(Regex("""\s+"""))
    if (p[0].isEmpty()) null else Triple(p[0], p.getOrNull(1)?.dropLast(1)?.toDoubleOrNull() ?: 1.0, p.getOrNull(1)?.endsWith("w") == true)
}.maxByOrNull { it.second }?.let { it.first to if (it.third) it.second.toInt() else 0 }

/** A mesma foto em tamanhos diferentes conta uma vez só. */
fun photoKey(url: String): String =
    if (isImage(url)) path(url).substringAfter("://").replace(Regex("""-\d{2,4}x\d{2,4}(?=\.\w+$)"""), "") else url

fun mergePhotos(a: List<Photo>, b: List<Photo>): List<Photo> {
    val out = LinkedHashMap<String, Photo>()
    (a + b).forEach { p ->
        val key = photoKey(p.url)
        val old = out[key]
        val resized = Regex("""-\d{2,4}x\d{2,4}\.\w+$""")
        out[key] = when {
            old == null -> p
            resized.containsMatchIn(path(old.url)) && !resized.containsMatchIn(path(p.url)) -> p
            resized.containsMatchIn(path(p.url)) && !resized.containsMatchIn(path(old.url)) -> old
            p.width.toLong() * p.height > old.width.toLong() * old.height -> p
            else -> old
        }
    }
    return out.values.toList()
}

fun findPhotos(html: String, base: String): List<Photo> {
    val out = ArrayList<Photo>()
    fun add(url: String?, thumb: String? = null, w: Int = 0, h: Int = 0) {
        val u = url?.let { absolute(base, it) } ?: return
        if (path(u).endsWith(".svg", true)) return
        out.add(Photo(u, thumb?.let { absolute(base, it) } ?: u, w, h))
    }
    metaTag.findAll(html).map { attrs(it.value) }.filter { it["property"] == "og:image" || it["name"] == "twitter:image" }
        .forEach { add(it["content"]) }
    val linked = HashMap<Int, String>()
    linkedImage.findAll(html).forEach { m ->
        val href = attrs(anchorTag.find(m.value)!!.value)["href"]?.let { absolute(base, it) }
        if (href != null && isImage(href)) linked[m.range.first + m.value.lowercase().lastIndexOf("<img")] = href
    }
    imgTag.findAll(html).forEach { m ->
        val a = attrs(m.value)
        val src = a["src"]?.takeIf { !it.startsWith("data:") }
        val lazy = a.entries.firstOrNull { (k, v) ->
            k.startsWith("data-") && Regex("src$|original|full|zoom|large|hi-?res|lazy").containsMatchIn(k) &&
                absolute(base, v)?.let(::isImage) == true
        }?.value
        val set = (a["srcset"] ?: a["data-srcset"])?.let(::bestOf)
        // o tamanho escrito na página é o da miniatura; não vale para a foto original
        val original = linked[m.range.first] ?: lazy
        add(original ?: set?.first ?: src, src ?: lazy ?: set?.first,
            if (original != null) 0 else maxOf(a["width"]?.toIntOrNull() ?: 0, set?.second ?: 0),
            if (original != null) 0 else a["height"]?.toIntOrNull() ?: 0)
    }
    anchorTag.findAll(html).mapNotNull { attrs(it.value)["href"]?.let { h -> absolute(base, h) } }.filter(::isImage)
        .forEach { add(it) }
    sourceTag.findAll(html).mapNotNull { attrs(it.value)["srcset"]?.let(::bestOf) }
        .filter { absolute(base, it.first)?.let(::isImage) == true }.forEach { add(it.first, w = it.second) }
    cssImage.findAll(html).forEach { add(unescapeHtml(it.groupValues[1])) }
    // galerias montadas por script guardam os endereços em JSON
    Regex("""https?://[^\s"'<>\\()]+?\.(?:jpe?g|png|webp|avif)(?:\?[^\s"'<>\\()]*)?(?=["'\\])""", I)
        .findAll(unescapeScript(html)).forEach { add(it.value) }
    return mergePhotos(out, emptyList())
}

/** Extensão pelo conteúdo do arquivo; null se não for imagem. */
fun imageType(b: ByteArray): String? {
    fun at(i: Int, s: String) = b.size >= i + s.length && s.indices.all { b[i + it] == s[it].code.toByte() }
    return when {
        b.size > 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() -> "jpg"
        at(1, "PNG") -> "png"
        at(0, "GIF8") -> "gif"
        at(0, "RIFF") && at(8, "WEBP") -> "webp"
        at(4, "ftypavif") || at(4, "ftypavis") -> "avif"
        at(4, "ftyphei") || at(4, "ftyphev") || at(4, "ftypmif1") -> "heic"
        at(0, "BM") -> "bmp"
        else -> null
    }
}

fun safeName(s: String, max: Int = 120): String {
    var out = s.replace(Regex("""[\\/:*?"<>|\p{Cntrl}]"""), " ").replace(Regex("""\s+"""), " ").trim(' ', '.')
    while (out.toByteArray().size > max) out = out.dropLast(if (out.last().isLowSurrogate()) 2 else 1)
    return out.trim().ifEmpty { "arquivo" }
}

/** Links de redirecionamento (Google, Facebook, Instagram) escondem o endereço real num parâmetro. */
fun unwrapUrl(url: String): String {
    val host = url.substringAfter("://").substringBefore('/').lowercase()
    val redirect = (host.startsWith("www.google.") && "/url?" in url) || host in setOf("l.facebook.com", "lm.facebook.com", "l.instagram.com")
    if (!redirect) return url
    val value = Regex("""[?&](?:q|u|url)=([^&#]+)""").find(url)?.groupValues?.get(1) ?: return url
    return runCatching { URLDecoder.decode(value, "UTF-8") }.getOrNull()?.takeIf { it.startsWith("http") } ?: url
}

/** Formato Netscape, o que o yt-dlp lê. Cada cookie só vale para o próprio site. */
fun cookieFile(byUrl: Map<String, String?>): String? {
    val lines = LinkedHashSet<String>()
    byUrl.forEach { (url, cookies) ->
        val host = url.substringAfter("://").substringBefore('/').substringBefore('?').substringBefore(':').removePrefix("www.").removePrefix("m.")
        val secure = if (url.startsWith("https")) "TRUE" else "FALSE"
        cookies?.split(';')?.map { it.trim() }?.filter { '=' in it && '\t' !in it }?.forEach {
            lines += listOf(".$host", "TRUE", "/", secure, "0", it.substringBefore('='), it.substringAfter('=')).joinToString("\t")
        }
    }
    return if (lines.isEmpty()) null else "# Netscape HTTP Cookie File\n" + lines.joinToString("\n") + "\n"
}
