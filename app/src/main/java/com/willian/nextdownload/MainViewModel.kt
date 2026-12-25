package com.willian.nextdownload

import android.app.Application
import android.webkit.CookieManager
import android.webkit.WebStorage
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.download.Job
import com.willian.nextdownload.download.Queue
import com.willian.nextdownload.engine.Engine
import com.willian.nextdownload.engine.Finder
import com.willian.nextdownload.engine.Found
import com.willian.nextdownload.engine.Http
import com.willian.nextdownload.engine.Insta
import com.willian.nextdownload.engine.Kind
import com.willian.nextdownload.engine.Listing
import com.willian.nextdownload.engine.Photo
import com.willian.nextdownload.engine.VideoItem
import com.willian.nextdownload.engine.extractUrl
import com.willian.nextdownload.engine.friendlyError
import com.willian.nextdownload.engine.parseInsta
import com.willian.nextdownload.engine.photoKey
import com.willian.nextdownload.engine.safeName
import com.willian.nextdownload.update.Release
import com.willian.nextdownload.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

object Tab {
    const val HOME = 0
    const val QUEUE = 1
    const val LIBRARY = 2
    const val MENU = 3
    const val UPDATE = 4
    const val PHOTOS = 5
    const val BROWSER = 6
    const val INSTA = 7
}

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var tab by mutableStateOf(Tab.HOME)
    var link by mutableStateOf("")
    var busy by mutableStateOf<String?>(null)
    var listing by mutableStateOf<Listing?>(null)
    var selected by mutableStateOf(setOf<Int>())
    var error by mutableStateOf<String?>(null)
    var message by mutableStateOf<String?>(null)
    var kind by mutableStateOf(Kind.valueOf(Prefs.kind))
    var videoQuality by mutableStateOf(Prefs.videoQuality)
    var audioQuality by mutableStateOf(Prefs.audioQuality)

    var release by mutableStateOf(Updater.found())
    var updateStatus by mutableStateOf<String?>(null)
    var updatePercent by mutableStateOf<Int?>(null)
    var updateFailed by mutableStateOf(false)

    var photoLink by mutableStateOf("")
    var photoBusy by mutableStateOf<String?>(null)
    var photoError by mutableStateOf<String?>(null)
    var photos by mutableStateOf<Found?>(null)
    /** Guarda a chave da foto, que não muda quando aparece uma versão maior dela. */
    var photoSelected by mutableStateOf(setOf<String>())
    var hideSmall by mutableStateOf(true)

    var browserUrl by mutableStateOf("")
    var browserFrom = Tab.HOME

    val insta = Insta(
        scope = viewModelScope,
        loggedIn = { "sessionid=" in Http.cookies("https://www.instagram.com/").orEmpty() },
        enqueue = { list ->
            Queue.add(getApplication(), list.map { (item, kind) -> Job(item, kind, when (kind) { Kind.VIDEO -> "best"; Kind.AUDIO -> Prefs.audioQuality; Kind.PHOTO -> "" }) })
            tab = Tab.QUEUE
        },
    )

    private var generation = 0
    private var analysis: kotlinx.coroutines.Job? = null
    private var photoSearch: kotlinx.coroutines.Job? = null

    private fun cancelAnalysis() {
        analysis?.cancel()
        Engine.cancel("analise-$generation")
        generation++
        busy = null
    }

    fun reset() {
        cancelAnalysis()
        link = ""
        listing = null
        error = null
    }

    fun analyze(text: String = link) {
        val url = extractUrl(text)
        if (url == null) {
            error = "Não achei um link nesse texto."
            return
        }
        if (toInsta(url)) return
        start(url) { pid, status ->
            Finder.videos(getApplication(), url, pid, status)
        }
    }

    /** Links do Instagram têm uma tela própria, que separa fotos, vídeos e destaques. */
    private fun toInsta(url: String): Boolean {
        if (parseInsta(url) == null) return false
        tab = Tab.INSTA
        insta.open(url)
        return true
    }

    private fun start(url: String, search: suspend (String, (String) -> Unit) -> Listing) {
        cancelAnalysis()
        val mine = generation
        link = url
        listing = null
        error = null
        tab = Tab.HOME
        busy = "Preparando…"
        analysis = viewModelScope.launch {
            val result = runCatching { search("analise-$mine") { if (mine == generation) busy = it } }
            if (mine != generation) return@launch
            busy = null
            result.onSuccess {
                listing = it
                selected = it.items.indices.toSet()
            }.onFailure { error = friendlyError(it.message) }
        }
    }

    fun openBrowser(url: String, from: Int) {
        browserUrl = extractUrl(url) ?: return
        browserFrom = from
        tab = Tab.BROWSER
    }

    fun videosFrom(found: Found) {
        if (!toInsta(found.url)) start(found.url) { pid, status -> Finder.fromBrowser(getApplication(), found, pid, status) }
    }

    fun findPhotos(text: String = photoLink) {
        val url = extractUrl(text)
        tab = Tab.PHOTOS
        if (url == null) {
            photoError = "Não achei um link nesse texto."
            return
        }
        if (toInsta(url)) return
        resetPhotos()
        photoLink = url
        photoBusy = "Preparando…"
        photoSearch = viewModelScope.launch {
            val result = runCatching { Finder.photos(getApplication(), url, { photoBusy = it }) { photos = it } }
            ensureActive()
            photoBusy = null
            result.onSuccess {
                photos = it
                if (it.photos.isEmpty()) photoError = "Não encontrei fotos nesse link."
            }.onFailure { photoError = friendlyError(it.message) }
        }
    }

    fun photosFrom(found: Found) {
        if (toInsta(found.url)) return
        resetPhotos()
        photoLink = found.url
        photos = found
        tab = Tab.PHOTOS
        if (found.photos.isEmpty()) photoError = "Não encontrei fotos nessa página."
    }

    fun resetPhotos() {
        photoSearch?.cancel()
        photoSearch = null
        photoBusy = null
        photoError = null
        photoLink = ""
        photos = null
        photoSelected = emptySet()
    }

    fun visiblePhotos(): List<Photo> = photos?.photos.orEmpty().filterNot { hideSmall && it.small }

    fun downloadPhotos() {
        val page = photos ?: return
        val list = visiblePhotos().filter { photoKey(it.url) in photoSelected }
        if (list.isEmpty()) return
        val title = safeName(page.title.ifBlank { "Foto" }, 90)
        val jobs = list.mapIndexed { i, p ->
            val name = if (list.size == 1) title else "$title (%02d)".format(i + 1)
            Job(VideoItem(p.url, name, 0, "", p.thumb, referer = page.url, userAgent = page.agent), Kind.PHOTO, "")
        }
        Queue.add(getApplication(), jobs)
        photoSelected = emptySet()
        tab = Tab.QUEUE
    }

    fun clearBrowser() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        insta.close()
        message = "Sessões e dados do navegador apagados."
    }

    fun download() {
        val list = listing ?: return
        val quality = if (kind == Kind.VIDEO) videoQuality else audioQuality
        val jobs = selected.sorted().mapNotNull { list.items.getOrNull(it) }.map { Job(it, kind, quality) }
        if (jobs.isEmpty()) return
        Queue.add(getApplication(), jobs)
        tab = Tab.QUEUE
    }

    fun updateEngine() {
        message = "Atualizando o motor…"
        viewModelScope.launch {
            message = withContext(Dispatchers.IO) {
                runCatching { Engine.update(getApplication()) }.getOrElse { "Não atualizou: " + friendlyError(it.message) }
            }
        }
    }

    fun onResume() {
        release = Updater.found()
        viewModelScope.launch(Dispatchers.IO) {
            runCatching { Engine.autoUpdate(getApplication()) }
        }
        if (Updater.isDue()) checkUpdate()
    }

    fun checkUpdate() {
        updateStatus = "Verificando…"
        updateFailed = false
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { Updater.check() } }
                .onSuccess {
                    release = it
                    updateStatus = if (it == null) "Você já tem a versão mais recente." else null
                }
                .onFailure { updateStatus = it.message }
        }
    }

    fun install(r: Release) {
        if (updatePercent != null) return
        updatePercent = 0
        updateFailed = false
        updateStatus = null
        viewModelScope.launch {
            withContext(Dispatchers.IO) { runCatching { Updater.install(getApplication(), r) { updatePercent = it } } }
                .onSuccess {
                    if (!it) updateStatus = "Ative a permissão para instalar, volte e toque em Atualizar agora de novo."
                }
                .onFailure {
                    updateFailed = true
                    updateStatus = "Falhou: " + (it.message ?: it.javaClass.simpleName)
                }
            updatePercent = null
        }
    }
}
