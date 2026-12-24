package com.willian.nextdownload

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.download.Job
import com.willian.nextdownload.download.Queue
import com.willian.nextdownload.engine.Engine
import com.willian.nextdownload.engine.Kind
import com.willian.nextdownload.engine.Listing
import com.willian.nextdownload.engine.extractUrl
import com.willian.nextdownload.engine.friendlyError
import com.willian.nextdownload.update.Release
import com.willian.nextdownload.update.Updater
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainViewModel(app: Application) : AndroidViewModel(app) {
    var tab by mutableStateOf(0)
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

    private var generation = 0

    private fun cancelAnalysis() {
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
            error = "O link parece inválido."
            return
        }
        cancelAnalysis()
        val mine = generation
        link = url
        listing = null
        error = null
        tab = 0
        busy = "Preparando o motor…"
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    Engine.autoUpdate(getApplication())
                    if (mine == generation) busy = "Verificando o link…"
                    Engine.analyze(getApplication(), url, "analise-$mine")
                }
            }
            if (mine != generation) return@launch
            busy = null
            result.onSuccess {
                listing = it
                selected = it.items.indices.toSet()
            }.onFailure { error = friendlyError(it.message) }
        }
    }

    fun download() {
        val list = listing ?: return
        val quality = if (kind == Kind.VIDEO) videoQuality else audioQuality
        val jobs = selected.sorted().mapNotNull { list.items.getOrNull(it) }.map { Job(it, kind, quality) }
        if (jobs.isEmpty()) return
        Queue.add(getApplication(), jobs)
        tab = 1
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
