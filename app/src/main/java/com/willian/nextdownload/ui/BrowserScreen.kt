package com.willian.nextdownload.ui

import android.net.Uri
import android.os.Message
import android.webkit.WebChromeClient
import android.webkit.WebView
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.engine.Sniffer
import com.willian.nextdownload.engine.extractUrl
import com.willian.nextdownload.engine.fullSizeWebView
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Links que abririam outra janela seguem na mesma tela se forem do próprio site; os de propaganda são ignorados. */
private object SameSiteWindows : WebChromeClient() {
    override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: Message?): Boolean {
        val target = view.hitTestResult.extra?.let(Uri::parse)
        if (isUserGesture && target?.host != null && target.host == Uri.parse(view.url.orEmpty()).host) view.loadUrl(target.toString())
        return false
    }
}

/** Página aberta dentro do app: o usuário navega, entra na conta ou dá play, e o app anota a mídia. */
@Composable
fun BrowserScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var web by remember { mutableStateOf<WebView?>(null) }
    var address by remember { mutableStateOf(vm.browserUrl) }
    var count by remember { mutableStateOf(0) }
    val sniffer = remember {
        Sniffer(context.applicationContext).apply {
            onUrl = { address = it }
        }
    }
    // a página muda o tempo todo; confere de novo a cada 3 segundos
    LaunchedEffect(web) {
        while (true) {
            delay(3000)
            web?.let { count = sniffer.read(it).media.size }
        }
    }
    BackHandler {
        val w = web
        if (w != null && w.canGoBack()) w.goBack() else vm.tab = vm.browserFrom
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = address,
                onValueChange = { address = it },
                modifier = Modifier.weight(1f),
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { extractUrl(address)?.let { web?.loadUrl(it) } }),
            )
            TextButton(onClick = { vm.tab = vm.browserFrom }) { Text("Fechar") }
        }
        AndroidView(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            factory = { c ->
                fullSizeWebView(c).also {
                    sniffer.attach(it)
                    it.webChromeClient = SameSiteWindows
                    it.loadUrl(vm.browserUrl)
                    web = it
                }
            },
            onRelease = {
                it.stopLoading()
                it.destroy()
            },
        )
        Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(
                if (count == 0) "Dê play no vídeo ou role a página até as fotos." else "$count endereço(s) de vídeo detectado(s). Toque em Pegar vídeo.",
                fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { web?.let { w -> scope.launch { vm.videosFrom(sniffer.read(w)) } } },
                    modifier = Modifier.weight(1f).height(50.dp),
                ) { Text("Pegar vídeo", fontWeight = FontWeight.Bold) }
                OutlinedButton(
                    onClick = { web?.let { w -> scope.launch { vm.photosFrom(sniffer.read(w)) } } },
                    modifier = Modifier.weight(1f).height(50.dp),
                ) { Text("Pegar fotos") }
            }
        }
    }
}
