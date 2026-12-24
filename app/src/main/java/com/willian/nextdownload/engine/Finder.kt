package com.willian.nextdownload.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.coroutines.coroutineContext

/**
 * Procura os vídeos de um link por etapas, da mais rápida à mais insistente:
 * motor, motor atualizado, motor com os cookies do navegador do app, leitura do HTML e, por fim, a página aberta de verdade.
 */
object Finder {
    private val network = listOf("getaddrinfo failed", "unable to resolve host", "no address associated", "name or service not known")

    private const val MAX = 40

    private val log = StringBuffer()

    /** Passo a passo da última busca, para o usuário copiar quando um site falhar. Endereços vão sem os parâmetros. */
    val report: String get() = log.toString()

    private fun note(text: String) {
        log.append(text).append('\n')
    }

    private fun short(url: String) = url.substringBefore('?').take(160)

    private suspend fun <T> io(block: () -> T): T = runInterruptible(Dispatchers.IO) { block() }

    /** runCatching que não engole o cancelamento. */
    private suspend fun <T> attempt(block: suspend () -> T): Result<T> {
        val r = runCatching { block() }
        coroutineContext.ensureActive()
        return r
    }

    suspend fun videos(context: Context, url: String, pid: String, status: (String) -> Unit): Listing {
        log.setLength(0)
        note("Link: ${short(url)}\nMotor: ${Engine.version(context)}")
        status("Verificando o link…")
        val first = attempt { io { Engine.analyze(context, VideoItem(url, "", 0, "", null), pid) } }
        first.onSuccess { return it }
        val error = first.exceptionOrNull()!!
        note("1. Motor: ${error.message?.trim()?.takeLast(300)}")
        val low = error.message.orEmpty().lowercase()
        if (network.any { it in low } || "drm" in low) throw error

        status("Atualizando o motor…")
        if (attempt { io { Engine.refresh(context) } }.getOrDefault(false)) {
            status("Tentando de novo com o motor atualizado…")
            attempt { io { Engine.analyze(context, VideoItem(url, "", 0, "", null), pid) } }.onSuccess { return it }
        }
        if (Http.cookies(url) != null) {
            status("Tentando com a sua sessão do navegador do app…")
            attempt { io { Engine.analyze(context, VideoItem(url, "", 0, "", null, cookies = true), pid) } }.onSuccess { return it }
        }

        status("Lendo a página…")
        val read = attempt { io { Http.page(url) } }
        note("2. HTML: " + (read.exceptionOrNull()?.message ?: "${read.getOrNull()?.html?.length} caracteres"))
        read.getOrNull()?.let { p ->
            val found = Found(p.url, pageTitle(p.html), metaContent(p.html, "og:image"), findMedia(p.html, p.url))
            fromPage(context, found, findEmbeds(p.html, p.url), pid, status)?.let { return it }
        }

        status("Abrindo a página para achar o vídeo…")
        val open = attempt { HiddenPage.load(context, url, wantPhotos = false) }
        note("3. Página aberta: " + (open.exceptionOrNull()?.message ?: open.getOrNull()?.title))
        open.getOrNull()?.let { found ->
            fromPage(context, found, emptyList(), pid, status)?.let { return it }
        }
        throw error
    }

    /** Chamado pelo navegador do app: a página já está aberta e pode ter o login do usuário. */
    suspend fun fromBrowser(context: Context, found: Found, pid: String, status: (String) -> Unit): Listing {
        log.setLength(0)
        note("Navegador do app: ${short(found.url)}\nMotor: ${Engine.version(context)}")
        fromPage(context, found, emptyList(), pid, status)?.let { return it }
        status("Verificando o link…")
        val engine = attempt { io { Engine.analyze(context, VideoItem(found.url, "", 0, "", null, userAgent = found.agent, cookies = true), pid) } }
        note("Motor: ${engine.exceptionOrNull()?.message?.trim()?.takeLast(300)}")
        return engine.getOrNull()
            ?: error("Ainda não vi nenhum vídeo nessa página. Abra de novo, dê play, espere o vídeo começar e toque em Pegar vídeo.")
    }

    private class Checked(val url: String, val kind: String?, val size: Long)

    private suspend fun fromPage(context: Context, page: Found, embeds: List<String>, pid: String, status: (String) -> Unit): Listing? {
        val title = page.title.ifBlank { "Vídeo" }
        val candidates = page.media.take(MAX)
        note("${page.media.size} endereço(s) suspeito(s), ${embeds.size} player(s) embutido(s)")
        if (candidates.isNotEmpty()) status("Conferindo ${candidates.size} endereço(s) de vídeo…")
        val checked = coroutineScope {
            val gate = Semaphore(6)
            candidates.map { url ->
                async {
                    gate.withPermit {
                        val p = attempt { io { Http.probe(url, page.referers[url] ?: page.url, page.agent) } }
                        val r = p.getOrNull()
                        note("  ${short(url)} -> " + (if (r != null) "${r.kind ?: "não é vídeo"} (${r.type}, ${r.size} bytes)" else p.exceptionOrNull()?.message))
                        // endereço que recusou o app ainda pode aceitar o motor, se parece uma lista
                        Checked(url, if (r != null) r.kind else if ("m3u8" in url || ".mpd" in url) "list" else null, r?.size ?: 0)
                    }
                }
            }.awaitAll()
        }.filter { it.kind != null && !(it.kind == "file" && it.size in 1..300_000) }

        val items = ArrayList<VideoItem>()
        val known = HashSet<String>()
        var formats = emptyList<FormatInfo>()
        for (c in checked) {
            // qualidades que já vieram dentro da lista principal
            if (c.url in known || c.url.substringBefore('?') in known) continue
            val base = VideoItem(c.url, title, 0, "", page.image, referer = page.referers[c.url] ?: page.url, userAgent = page.agent, cookies = true, named = true)
            var length = 0
            var found = listOf(FormatInfo(0, hasVideo = true, hasAudio = true, ext = "mp4", size = c.size))
            if (c.kind == "list") {
                status("Lendo as qualidades do vídeo ${items.size + 1}…")
                val result = attempt { io { Engine.analyze(context, base, pid) } }
                note("  motor em ${short(c.url)} -> " + (result.exceptionOrNull()?.message?.take(200) ?: "ok"))
                val list = result.getOrNull() ?: continue
                known += list.urls
                known += list.urls.map { it.substringBefore('?') }
                length = list.items.first().duration
                found = list.formats
            }
            known += c.url
            if (items.isEmpty()) formats = found
            items += base.copy(duration = length, title = if (items.isEmpty()) title else "$title (${items.size + 1})")
        }
        if (items.isNotEmpty()) {
            return Listing(if (items.size > 1) title else null, items, page.media.size > MAX, if (items.size == 1) formats else emptyList())
        }
        embeds.forEach { url ->
            status("Conferindo o player da página…")
            attempt { io { Engine.analyze(context, VideoItem(url, "", 0, "", null, referer = page.url), pid) } }.onSuccess { return it }
        }
        return null
    }

    suspend fun photos(context: Context, url: String, status: (String) -> Unit, onUpdate: (Found) -> Unit): Found {
        status("Lendo a página…")
        val read = attempt { io { Http.page(url) } }
        val p = read.getOrNull()
        if (p != null && p.type.startsWith("image/")) {
            return Found(p.url, safeName(p.url.substringBefore('?').substringAfterLast('/')).substringBeforeLast('.'), photos = listOf(Photo(p.url, p.url)))
        }
        val fixed = p?.let { Found(it.url, pageTitle(it.html), photos = findPhotos(it.html, it.url)) } ?: Found(url)
        if (fixed.photos.isNotEmpty()) onUpdate(fixed)
        status("Procurando mais fotos…")
        fun join(f: Found) = f.copy(title = f.title.ifBlank { fixed.title }, photos = mergePhotos(fixed.photos, f.photos))
        val open = attempt { HiddenPage.load(context, url, wantPhotos = true) { onUpdate(join(it)) } }.getOrNull()
        val all = open?.let(::join) ?: fixed
        if (all.photos.isEmpty()) read.exceptionOrNull()?.let { throw it }
        return all
    }
}
