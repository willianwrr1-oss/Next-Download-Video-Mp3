package com.willian.nextdownload.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.willian.nextdownload.BuildConfig
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.Tab
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.download.MediaSaver
import com.willian.nextdownload.download.Queue
import com.willian.nextdownload.engine.Engine
import com.willian.nextdownload.engine.Kind

@Composable
fun Line(title: String, value: String = "", onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 16.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, Modifier.weight(1f))
        Text(value, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Choice(title: String, options: List<Pair<String, String>>, current: String, onClose: () -> Unit, closeOnPick: Boolean = true, onPick: (String) -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        confirmButton = { TextButton(onClick = onClose) { Text("Fechar") } },
        title = { Text(title) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                options.forEach { (id, name) ->
                    Row(
                        Modifier.fillMaxWidth().selectable(selected = id == current) { if (closeOnPick) onClose(); onPick(id) }.padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = id == current, onClick = null)
                        Text(name, Modifier.padding(start = 12.dp, top = 8.dp, bottom = 8.dp))
                    }
                }
            }
        },
    )
}

private val themes = listOf("system" to "Sistema", "light" to "Claro", "dark" to "Escuro")
private val dests = listOf("media" to "Movies (vídeo) e Music (música)", "downloads" to "Downloads", "custom" to "Escolher pasta…")
private val videos = listOf("best" to "Melhor disponível", "1080" to "1080p", "720" to "720p", "480" to "480p", "360" to "360p")
private val audios = listOf("320" to "MP3 320 kbps", "192" to "MP3 192 kbps", "128" to "MP3 128 kbps", "m4a" to "M4A original")

private fun name(list: List<Pair<String, String>>, id: String) = list.firstOrNull { it.first == id }?.second ?: id

fun parallelName(n: Int) = if (n <= 1) "Um por vez" else "$n por vez"

/** Usada no Menu e na Fila. */
@Composable
fun ParallelChoice(onClose: () -> Unit) {
    val context = LocalContext.current
    Choice("Downloads ao mesmo tempo", (1..5).map { "$it" to parallelName(it) }, "${Prefs.parallel}", onClose) {
        Prefs.parallel = it.toInt()
        Queue.wake(context)
    }
}

@Composable
fun MenuScreen(vm: MainViewModel) {
    val context = LocalContext.current
    var dialog by remember { mutableStateOf("") }
    val close = { dialog = "" }
    val pickFolder = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            Prefs.treeUri = uri.toString()
            Prefs.dest = "custom"
        }
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Text("Menu", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Line("Instagram organizado", "Grade, reels, destaques") { vm.tab = Tab.INSTA }
        Line("Pasta de vídeos e músicas", MediaSaver.describe()) { dialog = "dest" }
        Line("Pasta das fotos", MediaSaver.describePhotos()) { dialog = "photos" }
        Line("Formato padrão", if (Prefs.kind == "AUDIO") "Música" else "Vídeo") { dialog = "kind" }
        Line("Qualidade padrão do vídeo", name(videos, Prefs.videoQuality)) { dialog = "video" }
        Line("Qualidade padrão da música", name(audios, Prefs.audioQuality)) { dialog = "audio" }
        Line("Aparência", name(themes, Prefs.theme)) { dialog = "theme" }
        Line("Downloads ao mesmo tempo", parallelName(Prefs.parallel)) { dialog = "parallel" }
        Line("Somente no Wi-Fi", if (Prefs.wifiOnly) "Ligado" else "Desligado") { Prefs.wifiOnly = !Prefs.wifiOnly }
        Line("Notificações", "Ajustes do Android") {
            context.startActivity(
                Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            )
        }
        Line("Atualizar motor agora (yt-dlp)", Engine.version(context)) { vm.updateEngine() }
        Line("Atualizar motor sozinho", if (Prefs.autoEngine) "Ligado" else "Desligado") { Prefs.autoEngine = !Prefs.autoEngine }
        Line("Navegador do app") { vm.openBrowser(vm.link.ifBlank { "https://www.google.com" }, Tab.MENU) }
        Line("Apagar dados do navegador", "Sessões e cookies") { vm.clearBrowser() }
        vm.message?.let { Text(it, color = MaterialTheme.colorScheme.primary) }
        Line("Update do app", if (vm.release != null) "Nova versão" else BuildConfig.VERSION_NAME) { vm.tab = Tab.UPDATE }
        Line("Ajuda e uso responsável") { dialog = "help" }
        Line("Sobre") { dialog = "about" }
    }
    when (dialog) {
        "dest" -> Choice("Pasta de destino", dests, Prefs.dest, close) {
            if (it == "custom") { pickFolder.launch(null) } else { Prefs.dest = it }
        }
        "photos" -> PhotoFolder(close)
        "kind" -> Choice("Formato padrão", listOf("AUDIO" to "Música", "VIDEO" to "Vídeo"), Prefs.kind, close) {
            Prefs.kind = it
            vm.kind = Kind.valueOf(it)
        }
        "video" -> Choice("Qualidade do vídeo", videos, Prefs.videoQuality, close) { Prefs.videoQuality = it; vm.videoQuality = it }
        "audio" -> Choice("Qualidade da música", audios, Prefs.audioQuality, close) { Prefs.audioQuality = it; vm.audioQuality = it }
        "parallel" -> ParallelChoice(close)
        "theme" -> Choice("Aparência", themes, Prefs.theme, close) { Prefs.theme = it }
        "help" -> AlertDialog(
            onDismissRequest = close,
            confirmButton = { TextButton(onClick = close) { Text("Fechar") } },
            title = { Text("Ajuda") },
            text = {
                Text(
                    "1. Copie o link e toque em Colar, ou use Compartilhar no outro app.\n" +
                        "2. Escolha Música ou Vídeo e a qualidade.\n" +
                        "3. Toque em Baixar e acompanhe na aba Fila.\n\n" +
                        "Fotos: cole o link na aba Fotos, marque as que quiser e escolha onde salvar.\n\n" +
                        "Instagram: abra Instagram organizado, digite o nome da página e entre na sua conta uma vez. " +
                        "Os arquivos vão para uma subpasta com o nome da página.\n\n" +
                        "Se o vídeo não for encontrado, use \"Abrir no navegador do app\" e dê play nele. " +
                        "Vídeos com proteção contra cópia (DRM), como os da Netflix, não podem ser baixados.\n\n" +
                        "Se um site parar de funcionar, use \"Atualizar motor agora\".\n\n" +
                        "Baixe apenas o que você tem direito de baixar."
                )
            },
        )
        "about" -> AlertDialog(
            onDismissRequest = close,
            confirmButton = { TextButton(onClick = close) { Text("Fechar") } },
            dismissButton = {
                TextButton(onClick = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:willian.wrr1@gmail.com")))
                    }
                }) { Text("Enviar e-mail") }
            },
            title = { Text("Sobre") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Next Download - Vídeo e MP3", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                    Text("Baixa vídeos, músicas e fotos a partir de um link.")
                    Text("Versão: ${BuildConfig.VERSION_NAME}\nÚltima atualização: ${BuildConfig.BUILD_DATE}\nCompatibilidade: Android 10 ou superior")
                    Text("Desenvolvido por Willian R Rocha\nContato: willian.wrr1@gmail.com")
                    Text(
                        "Proteção de dados: o aplicativo não coleta nem envia dados pessoais. A internet é usada para listar e baixar " +
                            "os links que você informar e para buscar atualizações no GitHub. Suas preferências e as sessões do navegador do app ficam somente neste aparelho.",
                        fontSize = 13.sp,
                    )
                }
            },
        )
    }
}
