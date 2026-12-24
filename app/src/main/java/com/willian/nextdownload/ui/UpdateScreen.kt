package com.willian.nextdownload.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.nextdownload.BuildConfig
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.Tab
import com.willian.nextdownload.data.Prefs
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val freqs = listOf(
    "manual" to "Só quando eu pedir", "open" to "Sempre que abrir", "daily" to "Uma vez por dia", "weekly" to "Uma vez por semana",
)

@Composable
fun UpdateScreen(vm: MainViewModel) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Update", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Versão instalada: ${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                val last = if (Prefs.updLast == 0L) "nunca"
                else SimpleDateFormat("dd/MM/yyyy HH:mm", Locale("pt", "BR")).format(Date(Prefs.updLast))
                Text("Última verificação: $last", color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = { vm.checkUpdate() }, modifier = Modifier.fillMaxWidth()) { Text("Verificar agora") }
                vm.updateStatus?.let { Text(it) }
            }
        }
        vm.release?.let { r ->
            Panel(Modifier.fillMaxWidth(), selected = true) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Nova versão ${r.name}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text("${r.date} · %.0f MB".format(r.size / 1048576.0), color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(r.notes)
                    val percent = vm.updatePercent
                    if (percent != null) {
                        LinearProgressIndicator(progress = { percent / 100f }, modifier = Modifier.fillMaxWidth())
                        Text("Baixando… $percent%")
                    } else {
                        Button(onClick = { vm.install(r) }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
                            Text("Atualizar agora", fontWeight = FontWeight.Bold)
                        }
                        if (vm.updateFailed) OutlinedButton(
                            onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(r.url))) },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Baixar pelo navegador") }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(onClick = { vm.tab = Tab.MENU }, modifier = Modifier.weight(1f)) { Text("Agora não") }
                            val ignored = Prefs.updIgnored == r.code
                            OutlinedButton(
                                onClick = { Prefs.updIgnored = if (ignored) 0L else r.code },
                                modifier = Modifier.weight(1f),
                            ) { Text(if (ignored) "Voltar a avisar" else "Ignorar versão") }
                        }
                    }
                }
            }
        }
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text("Busca automática", fontWeight = FontWeight.Bold)
                Line("Frequência", freqs.first { it.first == Prefs.updFreq }.second) { dialog = "freq" }
                if (Prefs.updFreq == "daily" || Prefs.updFreq == "weekly") {
                    Line("A partir das", "%02d:00".format(Prefs.updHour)) { dialog = "hour" }
                }
                Text("A busca acontece com o app aberto.", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    val close = { dialog = "" }
    if (dialog == "freq") Choice("Frequência", freqs, Prefs.updFreq, close) { Prefs.updFreq = it }
    if (dialog == "hour") Choice("Horário", (0..23).map { "$it" to "%02d:00".format(it) }, "${Prefs.updHour}", close) {
        Prefs.updHour = it.toInt()
    }
}
