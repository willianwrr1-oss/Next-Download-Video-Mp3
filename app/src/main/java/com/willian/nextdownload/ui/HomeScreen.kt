package com.willian.nextdownload.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.willian.nextdownload.BuildConfig
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.Tab
import com.willian.nextdownload.download.MediaSaver
import com.willian.nextdownload.engine.Finder
import com.willian.nextdownload.engine.Kind
import com.willian.nextdownload.engine.Listing
import com.willian.nextdownload.engine.Option
import com.willian.nextdownload.engine.audioOptions
import com.willian.nextdownload.engine.videoOptions

fun duration(s: Int): String = when {
    s <= 0 -> ""
    s >= 3600 -> "%d:%02d:%02d".format(s / 3600, s / 60 % 60, s % 60)
    else -> "%d:%02d".format(s / 60, s % 60)
}

private fun bytes(n: Long): String = if (n <= 0) "" else "≈ %.1f MB".format(n / 1048576.0)

@Composable
fun Panel(modifier: Modifier = Modifier, selected: Boolean = false, content: @Composable () -> Unit) {
    Card(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant),
        border = BorderStroke(
            if (selected) 2.dp else 1.dp,
            if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
        ),
    ) { content() }
}

@Composable
fun HomeScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val listing = vm.listing
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(18.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        item { Text("Next Download", fontSize = 22.sp, fontWeight = FontWeight.Bold) }
        item {
            LinkBox(
                link = vm.link, busy = vm.busy, error = vm.error,
                onLink = { vm.link = it }, onError = { vm.error = it }, onReset = { vm.reset() }, onSearch = { vm.analyze(it) },
            )
        }
        if (vm.error != null && vm.link.isNotBlank()) item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { vm.openBrowser(vm.link, Tab.HOME) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Abrir no navegador do app")
                }
                Text(
                    "Dê play no vídeo dentro da página e o app captura o endereço dele. Também serve para sites que pedem login.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                OutlinedButton(onClick = { vm.findPhotos(vm.link) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Procurar fotos nesse link")
                }
                TextButton(
                    onClick = {
                        val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clip.setPrimaryClip(ClipData.newPlainText("Relatório", "Next Download ${BuildConfig.VERSION_NAME}\n" + Finder.report))
                        Toast.makeText(context, "Relatório copiado.", Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text("Copiar relatório do erro") }
            }
        }

        if (listing == null) {
            if (vm.busy == null && vm.error == null) item {
                Text(
                    "Cole um link acima e toque em Verificar. Você também pode usar Compartilhar no YouTube e escolher Next Download.",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 24.dp),
                )
            }
            if (vm.busy == null) item {
                OutlinedButton(onClick = { vm.tab = Tab.INSTA }, modifier = Modifier.fillMaxWidth()) {
                    Text("Instagram: grade, reels e destaques")
                }
            }
        } else {
            val single = listing.items.size == 1
            if (single) item { Stage(listing) } else {
                item {
                    Column {
                        Text(
                            "${listing.items.size} vídeos encontrados" + (listing.title?.let { " · $it" } ?: ""),
                            fontWeight = FontWeight.Bold,
                        )
                        if (listing.truncated) Text("A lista é grande demais: mostrando os primeiros itens.", color = MaterialTheme.colorScheme.error)
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("${vm.selected.size} de ${listing.items.size} selecionados", Modifier.weight(1f), fontSize = 13.sp)
                            TextButton(onClick = { vm.selected = listing.items.indices.toSet() }) { Text("Marcar todos") }
                            TextButton(onClick = { vm.selected = emptySet() }) { Text("Desmarcar") }
                        }
                    }
                }
                itemsIndexed(listing.items) { i, v ->
                    val checked = i in vm.selected
                    val toggle: () -> Unit = { vm.selected = if (checked) vm.selected - i else vm.selected + i }
                    Panel(Modifier.fillMaxWidth().clickable { toggle() }) {
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = checked, onCheckedChange = { toggle() })
                            AsyncImage(
                                model = v.thumbnail, contentDescription = null, contentScale = ContentScale.Crop,
                                modifier = Modifier.size(80.dp, 45.dp).clip(RoundedCornerShape(8.dp))
                                    .background(MaterialTheme.colorScheme.outlineVariant),
                            )
                            Column(Modifier.padding(start = 10.dp)) {
                                Text(v.title, maxLines = 2, overflow = TextOverflow.Ellipsis, fontSize = 14.sp)
                                Text(
                                    listOf(duration(v.duration), v.channel).filter { it.isNotEmpty() }.joinToString(" · "),
                                    fontSize = 12.sp, maxLines = 1, color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }
            }
            item { Options(vm, listing) }
        }
    }
}

@Composable
private fun Stage(listing: Listing) {
    val v = listing.items.first()
    Box(
        Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(20.dp)).background(Color(0xFF3B1F2C)),
    ) {
        AsyncImage(model = v.thumbnail, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        Column(Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0xB3000000)).padding(14.dp)) {
            Text(v.title, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Text(
                listOf(v.channel, duration(v.duration)).filter { it.isNotEmpty() }.joinToString(" · "),
                color = Color.White, fontSize = 13.sp,
            )
        }
    }
}

@Composable
private fun Options(vm: MainViewModel, listing: Listing) {
    val audio = vm.kind == Kind.AUDIO
    val single = listing.items.size == 1
    val options: List<Option> =
        if (audio) audioOptions(listing.formats, if (single) listing.items.first().duration else 0)
        else videoOptions(listing.formats)
    val wanted = if (audio) vm.audioQuality else vm.videoQuality
    // qualidade preferida que este vídeo não tem: vale a mais próxima abaixo dela ou, na falta, a melhor
    val limit = wanted.toIntOrNull() ?: 0
    val quality = (options.firstOrNull { it.quality == wanted }
        ?: options.firstOrNull { (it.quality.toIntOrNull() ?: Int.MAX_VALUE) <= limit } ?: options.first()).quality
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            listOf(Triple(Kind.AUDIO, "♪ Música", "MP3 ou M4A"), Triple(Kind.VIDEO, "▶ Vídeo", "MP4")).forEach { (k, name, info) ->
                Panel(Modifier.weight(1f).clickable { vm.kind = k }, selected = vm.kind == k) {
                    Column(Modifier.padding(14.dp)) {
                        Text(name, fontWeight = FontWeight.Bold)
                        Text(info, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        Text(if (audio) "Qualidade do áudio" else "Qualidade do vídeo", fontSize = 13.sp)
        options.chunked(3).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { o ->
                    val pick: () -> Unit = { if (audio) { vm.audioQuality = o.quality } else { vm.videoQuality = o.quality } }
                    val content: @Composable () -> Unit = {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(o.label, maxLines = 1)
                            if (single && o.size > 0) Text(bytes(o.size), fontSize = 11.sp)
                        }
                    }
                    val m = Modifier.weight(1f).height(56.dp)
                    if (o.quality == quality) Button(onClick = pick, modifier = m, contentPadding = PaddingValues(2.dp)) { content() }
                    else OutlinedButton(onClick = pick, modifier = m, contentPadding = PaddingValues(2.dp)) { content() }
                }
                repeat(3 - row.size) { Box(Modifier.width(0.dp).weight(1f)) }
            }
        }
        Panel(Modifier.fillMaxWidth().clickable { vm.tab = Tab.MENU }) {
            Row(Modifier.padding(14.dp)) {
                Text("Salvar em ${MediaSaver.describe()}", Modifier.weight(1f))
                Text("Alterar", color = MaterialTheme.colorScheme.primary)
            }
        }
        val count = vm.selected.size
        Button(onClick = { vm.download() }, enabled = count > 0, modifier = Modifier.fillMaxWidth().height(54.dp)) {
            val what = if (audio) "música" else "vídeo"
            Text(
                if (single) "Baixar $what" else "Baixar $count selecionado(s)",
                fontSize = 16.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}

/** Campo do link com Colar, Limpar e Verificar; usado em Baixar e em Fotos. */
@Composable
fun LinkBox(
    link: String, busy: String?, error: String?,
    onLink: (String) -> Unit, onError: (String) -> Unit, onReset: () -> Unit, onSearch: (String) -> Unit,
) {
    val context = LocalContext.current
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = link,
                    onValueChange = onLink,
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Cole o link aqui") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { onSearch(link) }),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            val text = clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString()
                            if (text.isNullOrBlank()) onError("A área de transferência está vazia.") else onSearch(text)
                        },
                        modifier = Modifier.weight(1f).height(46.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) { Text("Colar") }
                    OutlinedButton(
                        onClick = onReset,
                        modifier = Modifier.weight(1f).height(46.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) { Text(if (busy != null) "Cancelar" else "Limpar") }
                    Button(
                        onClick = { onSearch(link) },
                        enabled = busy == null,
                        modifier = Modifier.weight(1.4f).height(46.dp),
                        contentPadding = PaddingValues(0.dp),
                    ) { Text("Verificar", fontWeight = FontWeight.Bold) }
                }
            }
        }
        if (busy != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(busy, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        if (error != null) Text(error, color = MaterialTheme.colorScheme.error)
    }
}
