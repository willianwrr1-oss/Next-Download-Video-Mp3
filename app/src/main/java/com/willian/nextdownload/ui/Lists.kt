package com.willian.nextdownload.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.nextdownload.data.Entry
import com.willian.nextdownload.data.History
import com.willian.nextdownload.download.Queue
import com.willian.nextdownload.download.Status

@Composable
fun QueueScreen() {
    val jobs by Queue.jobs.collectAsState()
    val context = LocalContext.current
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Fila de downloads", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        if (jobs.isEmpty()) item { Text("Nada na fila.") } else item {
            val active = jobs.filter { it.status != Status.CANCELED }
            val total = if (active.isEmpty()) 0f else
                active.sumOf { if (it.status == Status.DONE || it.status == Status.ERROR) 100 else it.percent } / (active.size * 100f)
            Column {
                LinearProgressIndicator(progress = { total }, modifier = Modifier.fillMaxWidth())
                Row {
                    TextButton(onClick = { Queue.cancelAll() }) { Text("Cancelar tudo") }
                    TextButton(onClick = { Queue.clearFinished() }) { Text("Limpar concluídos") }
                }
            }
        }
        items(jobs, key = { it.id }) { job ->
            Panel(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(job.item.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text("${job.label} · ${job.text}", fontSize = 13.sp,
                        color = if (job.status == Status.ERROR) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (job.status == Status.RUNNING) {
                        LinearProgressIndicator(progress = { job.percent / 100f }, modifier = Modifier.fillMaxWidth())
                    }
                    if (job.status == Status.RUNNING || job.status == Status.QUEUED) {
                        TextButton(onClick = { Queue.cancel(job.id) }) { Text("Cancelar") }
                    } else if (job.status != Status.DONE) {
                        TextButton(onClick = { Queue.retry(context, job) }) { Text("Tentar de novo") }
                    }
                }
            }
        }
    }
}

private fun send(context: Context, intent: Intent) {
    runCatching { context.startActivity(intent) }
        .onFailure { Toast.makeText(context, "Nenhum app para abrir este arquivo.", Toast.LENGTH_SHORT).show() }
}

private fun open(context: Context, e: Entry) = send(
    context,
    Intent(Intent.ACTION_VIEW).setDataAndType(Uri.parse(e.uri), e.mime).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
)

private fun share(context: Context, e: Entry) = send(
    context,
    Intent.createChooser(
        Intent(Intent.ACTION_SEND).setType(e.mime).putExtra(Intent.EXTRA_STREAM, Uri.parse(e.uri))
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION),
        "Compartilhar",
    ),
)

@Composable
fun LibraryScreen() {
    val context = LocalContext.current
    val list = History.all()
    LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item { Text("Biblioteca", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        if (list.isEmpty()) item { Text("Os arquivos baixados aparecem aqui.") }
        items(list) { e ->
            Panel(Modifier.fillMaxWidth().clickable { open(context, e) }) {
                Column(Modifier.padding(14.dp)) {
                    Text(e.title, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(e.info, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Row {
                        TextButton(onClick = { open(context, e) }) { Text("Abrir") }
                        TextButton(onClick = { share(context, e) }) { Text("Compartilhar") }
                        TextButton(onClick = { History.remove(e) }) { Text("Tirar da lista") }
                    }
                }
            }
        }
    }
}
