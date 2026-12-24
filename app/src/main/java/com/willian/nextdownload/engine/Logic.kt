package com.willian.nextdownload.engine

/** Regras sem dependência do Android (listagem, progresso e erros), iguais às da versão Windows. */

const val LIMIT = 500

data class VideoItem(
    val url: String,
    val title: String,
    val duration: Int,
    val channel: String,
    val thumbnail: String?,
    /** Posição dentro da página, quando o vídeo não tem link próprio. */
    val index: Int? = null,
    /** Preenchidos quando o endereço foi achado dentro de uma página. */
    val referer: String? = null,
    val userAgent: String? = null,
    val cookies: Boolean = false,
    /** Usar [title] como nome do arquivo, porque o endereço direto não traz um nome útil. */
    val named: Boolean = false,
    /** Subpasta dentro do destino, como "Instagram/pagina". */
    val folder: String = "",
)

data class FormatInfo(val height: Int, val hasVideo: Boolean, val hasAudio: Boolean, val ext: String, val size: Long)

data class Listing(
    val title: String?,
    val items: List<VideoItem>,
    val truncated: Boolean,
    /** Só preenchido quando o link é de um vídeo único. */
    val formats: List<FormatInfo> = emptyList(),
    /** Endereços das qualidades, para não listar a mesma mídia duas vezes. */
    val urls: Set<String> = emptySet(),
)

private fun Map<*, *>.str(key: String): String? = (this[key] as? String)?.takeIf { it.isNotBlank() }
private fun Map<*, *>.num(key: String): Double? = (this[key] as? Number)?.toDouble()

fun thumbnailOf(e: Map<*, *>): String? {
    val list = (e["thumbnails"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
    val small = list.filter { (it.num("width") ?: 0.0) >= 160 && it.str("url") != null }
        .minByOrNull { it.num("width")!! }
    val id = e.str("id")
    val youtube = (e.str("ie_key") ?: e.str("extractor_key") ?: "").startsWith("Youtube", true)
    return small?.str("url") ?: e.str("thumbnail") ?: list.lastOrNull()?.str("url")
        ?: if (youtube && id != null) "https://i.ytimg.com/vi/$id/mqdefault.jpg" else null
}

fun parseListing(root: Map<*, *>, pageUrl: String): Listing {
    if (root["entries"] !is List<*>) {
        val item = VideoItem(
            url = root.str("webpage_url") ?: pageUrl,
            title = root.str("title") ?: "Vídeo sem título",
            duration = root.num("duration")?.toInt() ?: 0,
            channel = root.str("channel") ?: root.str("uploader") ?: "",
            thumbnail = thumbnailOf(root),
        )
        val urls = (root["formats"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
            .flatMap { listOfNotNull(it.str("url"), it.str("manifest_url")) }.toSet()
        return Listing(null, listOf(item), false, formatsOf(root), urls)
    }
    val out = ArrayList<VideoItem>()
    val seen = HashSet<String>()
    val titles = HashMap<String, Int>()
    var truncated = false

    fun walk(node: Map<*, *>, page: String) {
        val entries = node["entries"] as? List<*> ?: return
        entries.forEachIndexed { pos, raw ->
            val e = raw as? Map<*, *> ?: return@forEachIndexed
            if (e["entries"] is List<*>) {
                walk(e, e.str("webpage_url") ?: page)
                return@forEachIndexed
            }
            val ie = e.str("ie_key")
            if (ie != null && ie.endsWith("Tab")) return@forEachIndexed
            val own = e.str("webpage_url") ?: e.str("url")
            val type = e.str("_type")
            val loose = own != null && own != page && (ie != null || type == "url" || type == "url_transparent")
            val index = if (loose) null else (e.num("playlist_index")?.toInt() ?: (pos + 1))
            val url = if (loose) own!! else page
            val key = if (index != null) "$url#$index" else e.str("id")?.let { "$ie:$it" } ?: url
            if (!seen.add(key)) return@forEachIndexed
            if (out.size >= LIMIT) {
                truncated = true
                return@forEachIndexed
            }
            var title = e.str("title") ?: "Vídeo ${out.size + 1}"
            if (index != null) {
                val n = (titles[title] ?: 0) + 1
                titles[title] = n
                if (n > 1) title = "$title ($n)"
            }
            out.add(
                VideoItem(url, title, e.num("duration")?.toInt() ?: 0,
                    e.str("channel") ?: e.str("uploader") ?: "", thumbnailOf(e), index)
            )
        }
    }
    walk(root, root.str("webpage_url") ?: pageUrl)
    if ((root.num("playlist_count") ?: 0.0) > LIMIT) truncated = true
    return Listing(root.str("title"), out, truncated)
}

fun formatsOf(root: Map<*, *>): List<FormatInfo> {
    val duration = root.num("duration") ?: 0.0
    return (root["formats"] as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty().map { f ->
        val size = f.num("filesize") ?: f.num("filesize_approx")
            ?: f.num("tbr")?.let { it * 1000 / 8 * duration } ?: 0.0
        FormatInfo(
            height = f.num("height")?.toInt() ?: 0,
            // sem informação não quer dizer "não tem": o motor escreve "none" quando sabe
            hasVideo = f.str("vcodec") != "none",
            hasAudio = f.str("acodec") != "none",
            ext = f.str("ext") ?: "",
            size = size.toLong(),
        )
    }
}

enum class Kind { VIDEO, AUDIO, PHOTO }

/** quality: vídeo = "best"/"1080"/"720"/"480"/"360"; música = "320"/"192"/"128"/"m4a". */
data class Option(val quality: String, val label: String, val size: Long)

fun videoOptions(formats: List<FormatInfo>): List<Option> {
    val audio = formats.filter { it.hasAudio && !it.hasVideo }.maxOfOrNull { it.size } ?: 0L
    fun sizeAt(limit: Int): Long {
        val best = formats.filter { it.hasVideo && it.height in 1..limit }
            .maxWithOrNull(compareBy<FormatInfo>({ it.height }, { it.size })) ?: return 0L
        return if (best.size == 0L) 0L else best.size + if (best.hasAudio) 0L else audio
    }
    // listas com vários vídeos não trazem as qualidades de cada um: mostra as comuns
    val heights = if (formats.isEmpty()) listOf(1080, 720, 480, 360)
    else formats.filter { it.hasVideo && it.height > 0 }.map { it.height }.distinct().sortedDescending().take(8)
    return listOf(Option("best", "Melhor", sizeAt(100000))) + heights.map { Option("$it", "${it}p", sizeAt(it)) }
}

fun audioOptions(formats: List<FormatInfo>, duration: Int): List<Option> {
    val mp3 = listOf("128", "192", "320").map { Option(it, "$it kbps", it.toLong() * 1000 / 8 * duration) }
    val m4a = formats.filter { it.hasAudio && !it.hasVideo && it.ext == "m4a" }.maxOfOrNull { it.size } ?: 0L
    return mp3 + Option("m4a", "M4A", m4a)
}

fun formatSelector(quality: String): String =
    if (quality == "best") "bv*+ba/b" else "bv*[height<=$quality]+ba/b[height<=$quality]/bv*+ba/b"

/** Acompanha as linhas do yt-dlp para que a barra não chegue a 100% duas vezes (vídeo + áudio). */
class Progress {
    private var stages = 1
    private var stage = -1
    var percent = 0
        private set
    var text = "Iniciando…"
        private set

    private val speed = Regex("""\bat\s+([\d.]+\s?[KMG]iB/s)""")

    private val share = Regex("""\[download\]\s+(\d+(?:\.\d+)?)%""")

    fun feed(last: Float, eta: Long, line: String) {
        // a biblioteca não entende "100%" sem casa decimal e repetiria o valor anterior
        val value = share.find(line)?.groupValues?.get(1)?.toFloatOrNull() ?: last
        when {
            line.startsWith("[info]") && line.contains("format(s):") ->
                stages = line.substringAfter("format(s):").trim().split("+").size
            line.startsWith("[download] Destination:") -> stage++
            line.startsWith("[Merger]") || line.startsWith("[ExtractAudio]") ||
                line.startsWith("[Metadata]") || line.startsWith("[VideoRemuxer]") -> {
                percent = 99
                text = "Convertendo…"
            }
            line.startsWith("[download]") && line.contains("%") && value >= 0f -> {
                val s = stage.coerceIn(0, stages - 1)
                val p = ((s + value / 100f) / stages * 100).toInt().coerceIn(0, 99)
                percent = maxOf(percent, p)
                val rate = speed.find(line)?.groupValues?.get(1)?.let { " · $it" } ?: ""
                val left = if (eta > 0) " · faltam %d:%02d".format(eta / 60, eta % 60) else ""
                text = if (value >= 100f && s == stages - 1) "Processando…" else "$percent%$rate$left"
            }
        }
    }
}

fun friendlyError(raw: String?): String {
    val t = raw.orEmpty()
    val low = t.lowercase()
    return when {
        "no video in this post" in low || "no video formats found" in low ->
            "Esse link não tem vídeo, só fotos. Use a aba Fotos."
        "drm" in low -> "Esse vídeo tem proteção contra cópia (DRM) e não pode ser baixado."
        "login required" in low || "log in" in low || "only available for registered users" in low ||
            "account cookies" in low || "empty media response" in low ->
            "O site só mostra esse conteúdo para quem está conectado. Abra no navegador do app e entre na sua conta."
        "available in your country" in low || "geo restrict" in low || "geo-restrict" in low ->
            "Esse vídeo não está liberado para o seu país."
        "has no attribute" in low || "keyerror" in low || "typeerror" in low || "is not subscriptable" in low ||
            "unable to extract" in low || "please report this issue" in low ->
            "O motor não conseguiu ler esse site e nenhum vídeo foi achado na página. Tente abrir no navegador do app e dar play."
        "timed out" in low || "timeout" in low -> "O site demorou demais para responder. Tente de novo."
        "unsupported url" in low -> "Não encontrei vídeos baixáveis nesse link (site não suportado)."
        "sign in to confirm" in low -> "O site pediu verificação anti-robô ou login. Tente de novo mais tarde."
        "private video" in low -> "Esse vídeo é privado."
        "video unavailable" in low -> "Vídeo indisponível."
        "members-only" in low -> "Conteúdo exclusivo para membros."
        "getaddrinfo failed" in low || "unable to resolve host" in low ||
            "no address associated" in low || "name or service not known" in low ->
            "Sem conexão com a internet (ou o site está fora do ar)."
        "http error 403" in low -> "O site recusou o acesso (403). Atualize o motor no Menu e tente de novo."
        "http error 404" in low -> "Página não encontrada (404)."
        "unable to download webpage" in low -> "Não consegui abrir a página. Verifique o link e a conexão."
        "is not a valid url" in low -> "O link parece inválido."
        "ffmpeg not found" in low || "ffmpeg is not installed" in low -> "FFmpeg não encontrado — a conversão não está disponível."
        else -> {
            val lines = t.lines().filter { it.isNotBlank() }
            val last = lines.lastOrNull { it.startsWith("ERROR:") } ?: lines.lastOrNull() ?: "Erro desconhecido."
            last.removePrefix("ERROR:").trim().replace(Regex("""^\[[^\]]+\]\s*([^\s:]+:\s)?"""), "").take(220)
        }
    }
}

/** Aceita o texto inteiro de um compartilhamento, com o link no meio, e links sem https://. */
fun extractUrl(text: String): String? {
    val found = Regex("""https?://[^\s<>"']+""", RegexOption.IGNORE_CASE).find(text)?.value
        ?: Regex("""(?:[\w-]+\.)+[a-zA-Z]{2,}/[^\s<>"']+""").find(text)?.value
        ?: text.trim().takeIf { Regex("""(?:[\w-]+\.)+[a-zA-Z]{2,}""").matches(it) }
        ?: return null
    var url = found.trimEnd('.', ',', ';', ':', '!', '?', '"', '»', '”')
    if (url.endsWith(")") && '(' !in url) url = url.trimEnd(')')
    if (!url.contains("://")) url = "https://$url"
    val scheme = url.substringBefore("://").lowercase()
    return unwrapUrl(scheme + "://" + url.substringAfter("://"))
}
