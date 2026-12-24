package com.willian.nextdownload.download

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat
import com.willian.nextdownload.engine.Engine
import com.willian.nextdownload.engine.Kind
import com.willian.nextdownload.engine.VideoItem
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import java.util.UUID

enum class Status { QUEUED, RUNNING, DONE, ERROR, CANCELED }

data class Job(
    val item: VideoItem,
    val kind: Kind,
    val quality: String,
    val id: String = UUID.randomUUID().toString(),
    val status: Status = Status.QUEUED,
    val percent: Int = 0,
    val text: String = "Na fila",
) {
    val label: String get() = when {
        kind == Kind.PHOTO -> "Foto"
        kind == Kind.VIDEO -> "MP4 · " + if (quality == "best") "melhor" else "${quality}p"
        quality == "m4a" -> "M4A"
        else -> "MP3 · $quality kbps"
    }
}

object Queue {
    val jobs = MutableStateFlow<List<Job>>(emptyList())

    fun add(context: Context, list: List<Job>) {
        jobs.update { it + list }
        ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
    }

    /** Depois de aumentar o limite: preenche as vagas novas sem esperar um download terminar. */
    fun wake(context: Context) {
        if (jobs.value.any { it.status == Status.QUEUED }) {
            ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
        }
    }

    fun change(id: String, block: (Job) -> Job) = jobs.update { l -> l.map { if (it.id == id) block(it) else it } }

    fun find(id: String) = jobs.value.firstOrNull { it.id == id }

    fun cancel(id: String) {
        change(id) {
            if (it.status == Status.QUEUED || it.status == Status.RUNNING)
                it.copy(status = Status.CANCELED, text = "Cancelado") else it
        }
        Engine.cancel(id)
    }

    fun cancelAll() = jobs.value
        .filter { it.status == Status.QUEUED || it.status == Status.RUNNING }
        .forEach { cancel(it.id) }

    fun retry(context: Context, job: Job) {
        jobs.update { l -> l.filterNot { it.id == job.id } }
        add(context, listOf(Job(job.item, job.kind, job.quality)))
    }

    fun clearFinished() = jobs.update { l -> l.filter { it.status == Status.QUEUED || it.status == Status.RUNNING } }
}
