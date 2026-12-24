package com.willian.nextdownload.ui

import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.Tab
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.download.MediaSaver
import com.willian.nextdownload.engine.Http
import com.willian.nextdownload.engine.Photo
import com.willian.nextdownload.engine.photoKey

/** Escolha da pasta das fotos, usada aqui e no Menu. */
@Composable
fun PhotoFolder(onClose: () -> Unit) {
    val context = LocalContext.current
    val pick = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            context.contentResolver.takePersistableUriPermission(
                uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            Prefs.photoTree = uri.toString()
            Prefs.photoDest = "custom"
        }
        onClose()
    }
    val options = listOf("media" to "Galeria (Pictures/Next Download)", "downloads" to "Downloads", "custom" to "Escolher pasta…")
    // a janela só fecha depois da escolha: se fechasse antes, a resposta do seletor se perderia
    Choice("Pasta das fotos", options, Prefs.photoDest, onClose, closeOnPick = false) {
        if (it == "custom") {
            pick.launch(null)
        } else {
            Prefs.photoDest = it
            onClose()
        }
    }
}

@Composable
fun PhotosScreen(vm: MainViewModel) {
    var folder by remember { mutableStateOf(false) }
    val list = vm.visiblePhotos()
    val chosen = list.count { photoKey(it.url) in vm.photoSelected }
    Column(Modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(18.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Fotos", fontSize = 22.sp, fontWeight = FontWeight.Bold)
                    LinkBox(
                        link = vm.photoLink, busy = vm.photoBusy, error = vm.photoError,
                        onLink = { vm.photoLink = it }, onError = { vm.photoError = it },
                        onReset = { vm.resetPhotos() }, onSearch = { vm.findPhotos(it) },
                    )
                    val found = vm.photos
                    if (found == null && vm.photoBusy == null && vm.photoError == null) Text(
                        "Cole o link de uma página e toque em Verificar. As fotos aparecem aqui para você marcar as que quer salvar.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (found != null && found.photos.isNotEmpty()) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("$chosen de ${list.size} marcadas", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                            TextButton(onClick = { vm.photoSelected = list.map { photoKey(it.url) }.toSet() }) { Text("Marcar todas") }
                            TextButton(onClick = { vm.photoSelected = emptySet() }) { Text("Desmarcar") }
                        }
                        val hidden = found.photos.count { it.small }
                        if (hidden > 0) Row(
                            Modifier.fillMaxWidth().clickable { vm.hideSmall = !vm.hideSmall },
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Checkbox(checked = vm.hideSmall, onCheckedChange = { vm.hideSmall = it })
                            Text("Ocultar ícones e miniaturas ($hidden)", fontSize = 13.sp)
                        }
                    }
                    if (vm.photoBusy == null && vm.photoLink.isNotBlank() && (found != null || vm.photoError != null)) {
                        OutlinedButton(onClick = { vm.openBrowser(vm.photoLink, Tab.PHOTOS) }, modifier = Modifier.fillMaxWidth()) {
                            Text("Faltou alguma? Abrir no navegador do app")
                        }
                    }
                }
            }
            items(list, key = { photoKey(it.url) }) { p -> PhotoCell(vm, p) }
        }
        if (list.isNotEmpty()) Column(Modifier.padding(horizontal = 18.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Panel(Modifier.fillMaxWidth().clickable { folder = true }) {
                Row(Modifier.padding(14.dp)) {
                    Text("Salvar em ${MediaSaver.describePhotos()}", Modifier.weight(1f), maxLines = 1)
                    Text("Alterar", color = MaterialTheme.colorScheme.primary)
                }
            }
            Button(onClick = { vm.downloadPhotos() }, enabled = chosen > 0, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text(
                    when (chosen) {
                        0 -> "Marque as fotos para baixar"
                        1 -> "Baixar 1 foto"
                        else -> "Baixar $chosen fotos"
                    },
                    fontSize = 16.sp, fontWeight = FontWeight.Bold,
                )
            }
        }
    }
    if (folder) PhotoFolder { folder = false }
}

@Composable
private fun PhotoCell(vm: MainViewModel, p: Photo) {
    val context = LocalContext.current
    val key = photoKey(p.url)
    val checked = key in vm.photoSelected
    val toggle: () -> Unit = { vm.photoSelected = if (checked) vm.photoSelected - key else vm.photoSelected + key }
    val page = vm.photos
    val request = remember(p.thumb, page?.url) {
        ImageRequest.Builder(context).data(p.thumb)
            .addHeader("Referer", page?.url ?: p.thumb)
            .addHeader("User-Agent", page?.agent ?: Http.AGENT)
            .crossfade(true).build()
    }
    Box(
        Modifier.aspectRatio(1f).clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.outlineVariant).clickable { toggle() },
    ) {
        AsyncImage(model = request, contentDescription = "Foto", contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
        if (checked) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
        Checkbox(checked = checked, onCheckedChange = { toggle() }, modifier = Modifier.align(Alignment.TopEnd))
        if (p.width > 0 && p.height > 0) Text(
            "${p.width}×${p.height}", color = Color.White, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.BottomStart).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}
