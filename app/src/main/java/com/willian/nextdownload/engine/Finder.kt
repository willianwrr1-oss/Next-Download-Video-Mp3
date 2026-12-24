package com.willian.nextdownload.engine

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.runInterruptible
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

/**
 * Procura os vídeos de um link por etapas, da mais rápida à mais insistente:
 * motor, motor atualizado, motor com os cookies do navegador do app, leitura do HTML e, por fim, a página aberta de verdade.
 */
object Finder {
    private val network = listOf("getaddrinfo failed", "unable to resolve host", "no address associated", "name or service not known")

    private suspend fun <T> io(block: () -> T): T = runInterruptible(Dispatchers.IO) { block() }

    /** runCatching que não engole o cancelamento. */
    private suspend fun <T> attempt(block: suspend () -> T): Result<T> {
        val r = runCatching { block() }
        coroutineContext.ensureActive()
        return r
    }

    suspend fun videos(context: Context, url: String, pid: String, status: (String) -> Unit): Listing {
        status("Verificando o link…")
        val first = attempt { io { Engine.analyze(context, VideoItem(url, "", 0, "", null), pid) } }
        first.onSuccess { return it }
        val error = first.exceptionOrNull()!!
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
        attempt { io { Http.page(url) } }.getOrNull()?.let { p ->
            val found = Found(p.url, pageTitle(p.html), metaContent(p.html, "og:image"), findMedia(p.html, p.url))
            fromPage(context, found, findEmbeds(p.html, p.url), pid, status)?.let { return it }
        }

        status("Abrindo a página para achar o vídeo…")
        attempt { HiddenPage.load(context, url, wantPhotos = false) }.getOrNull()?.let { found ->
            fromPage(context, found, emptyList(), pid, status)?.let { return it }
        }
        throw error
    }

    /** Chamado pelo navegador do app: a página já está aberta e pode ter o login do usuário. */
    suspend fun fromBrowser(context: Context, found: Found, pid: String, status: (String) -> Unit): Listing {
        if (found.media.isNotEmpty()) fromPage(context, found, emptyList(), pid, status)?.let { return it }
        status("Verificando o link…")
        return io { Engine.analyze(context, VideoItem(found.url, "", 0, "", null, userAgent = found.agent, cookies = true), pid) }
    }

    private suspend fun fromPage(context: Context, page: Found, embeds: List<String>, pid: String, status: (String) -> Unit): Listing? {
        val title = page.title.ifBlank { "Vídeo" }
        val items = ArrayList<VideoItem>()
        val known = HashSet<String>()
        var formats = emptyList<FormatInfo>()
        val candidates = page.media.take(8)
        candidates.forEachIndexed { i, url ->
            // qualidades que já vieram dentro da lista principal
            if (url in known) return@forEachIndexed
            status("Conferindo vídeo ${i + 1} de ${candidates.size}…")
            val probe = VideoItem(url, title, 0, "", page.image, referer = page.referers[url] ?: page.url, userAgent = page.agent, cookies = true, named = true)
            val result = attempt { io { Engine.analyze(context, probe, pid) } }.getOrNull() ?: return@forEachIndexed
            known += result.urls
            if (items.isEmpty()) formats = result.formats
            items += probe.copy(
                duration = result.items.first().duration,
                title = if (items.isEmpty()) title else "$title (${items.size + 1})",
            )
        }
        if (items.isNotEmpty()) {
            return Listing(if (items.size > 1) title else null, items, page.media.size > 8, if (items.size == 1) formats else emptyList())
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
