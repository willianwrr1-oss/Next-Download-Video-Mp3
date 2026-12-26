package com.willian.nextdownload.ui

import android.annotation.SuppressLint
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.webkit.ConsoleMessage
import android.webkit.CookieManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.Toast
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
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
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.willian.nextdownload.BuildConfig
import com.willian.nextdownload.MainViewModel
import com.willian.nextdownload.Tab
import com.willian.nextdownload.data.Prefs
import com.willian.nextdownload.data.SavedPages
import com.willian.nextdownload.engine.Insta
import com.willian.nextdownload.engine.InstaFolder
import com.willian.nextdownload.engine.InstaPage
import com.willian.nextdownload.engine.InstaPost
import com.willian.nextdownload.engine.Only
import com.willian.nextdownload.engine.Section
import com.willian.nextdownload.engine.fullSizeWebView
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONTokener
import java.util.Collections

@SuppressLint("SetJavaScriptEnabled")
private class InstaWeb(context: Context, val web: WebView, private val note: (String) -> Unit) : InstaPage {
    private val script = context.assets.open("insta.js").bufferedReader().readText()
    private val failed: MutableSet<String> = Collections.synchronizedSet(HashSet())
    private val early = WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)

    init {
        web.settings.apply {
            javaScriptEnabled = true
            domStorageEnabled = true
            allowFileAccess = false
            allowContentAccess = false
            // respeita a largura de celular que a página pede, sem cortar os lados
            useWideViewPort = true
            loadWithOverviewMode = true
            mediaPlaybackRequiresUserGesture = true
            setSupportMultipleWindows(true)
        }
        CookieManager.getInstance().setAcceptThirdPartyCookies(web, true)
        if (early) WebViewCompat.addDocumentStartJavaScript(web, script, setOf("https://www.instagram.com", "https://*.instagram.com"))
        web.webViewClient = object : WebViewClient() {
            // links instagram:// abririam o aplicativo oficial
            override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean = request.url.scheme != "https"

            override fun onPageStarted(view: WebView, url: String, favicon: Bitmap?) {
                if (!early && "instagram.com/" in url) view.evaluateJavascript(script, null)
            }

            override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
                val host = request.url.host.orEmpty()
                if (failed.add(host + error.errorCode)) note("  não carregou $host: ${error.description}")
            }

            override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
                note("  o navegador do Android fechou a página")
                return true
            }
        }
        web.webChromeClient = object : WebChromeClient() {
            override fun onConsoleMessage(m: ConsoleMessage): Boolean {
                if (m.messageLevel() == ConsoleMessage.MessageLevel.ERROR && failed.add(m.message().take(60))) note("  erro na página: ${m.message().take(160)}")
                return true
            }
        }
    }

    override fun load(url: String) = web.loadUrl(url)

    override suspend fun eval(script: String): String {
        val answer = CompletableDeferred<String>()
        web.evaluateJavascript(script) { answer.complete(it ?: "") }
        val raw = withTimeoutOrNull(8000) { answer.await() } ?: return ""
        return runCatching { JSONTokener(raw).nextValue() as? String }.getOrNull().orEmpty()
    }
}

@Composable
fun InstaScreen(vm: MainViewModel) {
    val context = LocalContext.current
    val insta = vm.insta
    BackHandler {
        when {
            insta.showPage -> insta.back()
            insta.folder != null -> insta.closeFolder()
            insta.user.isNotEmpty() -> insta.close()
            else -> vm.tab = Tab.HOME
        }
    }
    Column(Modifier.fillMaxSize().imePadding()) {
        Box(Modifier.weight(1f).fillMaxWidth()) {
            // a página fica sempre atrás da lista: o Instagram só carrega mais itens quando ela está na tela
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { c -> fullSizeWebView(c).also { insta.attach(InstaWeb(c, it, insta::note)) } },
                update = {
                    // as duas juntas: só a primeira deixaria os campos de login sem teclado
                    it.isFocusable = insta.showPage
                    it.isFocusableInTouchMode = insta.showPage
                },
                onRelease = {
                    insta.detach()
                    it.stopLoading()
                    it.destroy()
                },
            )
            if (!insta.showPage) Organizer(vm, insta)
        }
        if (insta.showPage) Column(
            Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            if (insta.blank) {
                Text(
                    "A página continua em branco. Se você usa VPN ou bloqueador, libere o Next Download e toque em Recarregar.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.error,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { insta.login() }, modifier = Modifier.weight(1f)) { Text("Recarregar") }
                    OutlinedButton(onClick = { copyReport(context, insta) }, modifier = Modifier.weight(1f)) { Text("Copiar relatório") }
                }
            } else Text("Entre na sua conta ou siga o que o Instagram pedir. Depois volte para a lista.", fontSize = 13.sp)
            Button(onClick = { insta.back() }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Pronto, voltar à lista") }
        }
    }
}

private fun copyReport(context: Context, insta: Insta) {
    val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    clip.setPrimaryClip(ClipData.newPlainText("Relatório", "Next Download ${BuildConfig.VERSION_NAME}\n" + insta.report))
    Toast.makeText(context, "Relatório copiado.", Toast.LENGTH_SHORT).show()
}

@Composable
private fun Organizer(vm: MainViewModel, insta: Insta) {
    val folder = insta.folder
    val posts = insta.visible()
    val highlights = if (folder == null && insta.section == Section.HIGHLIGHTS) insta.visibleHighlights() else emptyList()
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        LazyVerticalGrid(
            columns = GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(14.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }) { Header(insta, posts, highlights.size) }
            items(highlights, key = { it.id }) { f -> HighlightCell(f) { insta.openHighlight(f) } }
            // um link de item único já aparece no cartão; a grade só serve quando há mais de um
            if (insta.direct == null || (folder?.items?.size ?: 0) > 1) items(posts, key = { it.code }) { p -> PostCell(insta, p) }
            val pages = folder == null && (insta.section == Section.GRID || insta.section == Section.REELS)
            if (pages && insta.loaded() > 0) item(span = { GridItemSpan(maxLineSpan) }) { Footer(insta) }
        }
        if (insta.selected.isNotEmpty()) Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            OutlinedButton(onClick = { insta.selected = emptyMap() }, modifier = Modifier.weight(1f).height(52.dp)) { Text("Desmarcar") }
            Button(onClick = { insta.download() }, enabled = insta.busy == null, modifier = Modifier.weight(2f).height(52.dp)) {
                Text("Baixar ${insta.selected.values.sumOf { it.count }} arquivo(s)", fontWeight = FontWeight.Bold)
            }
        }
    }
}

/** Fim da lista: carrega sozinho quando o usuário chega aqui. */
@Composable
private fun Footer(insta: Insta) {
    val filtering = insta.filter.isNotBlank() || insta.only != Only.ALL
    val ended = insta.section in insta.ended
    // com filtro a lista fica curta e o fim está sempre visível; aí só avança pelo botão
    LaunchedEffect(insta.section, insta.loaded()) {
        delay(400)
        if (!filtering && !ended && insta.busy == null && insta.error == null) insta.more()
    }
    Column(Modifier.padding(vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val busy = insta.busy
        if (busy != null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Text(busy, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else if (ended) {
            Text("A página parou de entregar publicações.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(onClick = { insta.retryMore() }, modifier = Modifier.fillMaxWidth().height(50.dp)) { Text("Tentar carregar mais") }
        } else OutlinedButton(onClick = { insta.more(5) }, modifier = Modifier.fillMaxWidth().height(50.dp)) {
            Text(if (filtering) "Procurar em mais publicações" else "Carregar mais")
        }
    }
}

@Composable
private fun Header(insta: Insta, posts: List<InstaPost>, highlights: Int) {
    val context = LocalContext.current
    val folder = insta.folder
    val muted = MaterialTheme.colorScheme.onSurfaceVariant
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Instagram", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = insta.text, onValueChange = { insta.text = it }, modifier = Modifier.weight(1f), singleLine = true,
                placeholder = { Text("@pagina ou link do post") },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = { insta.open(insta.text) }),
            )
            Button(onClick = { insta.open(insta.text) }) { Text("Abrir") }
        }
        OutlinedButton(
            onClick = {
                val clip = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                val copied = clip.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                if (copied.isBlank()) insta.error = "A área de transferência está vazia."
                else {
                    insta.text = copied.trim()
                    insta.open(copied)
                }
            },
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Colar link") }
        if (insta.user.isEmpty() && folder == null) {
            val saved = SavedPages.list
            Text(if (saved.isEmpty()) "Páginas salvas" else "Páginas salvas (${saved.size})", fontWeight = FontWeight.Bold)
            if (saved.isEmpty()) Text("Nenhuma página salva ainda. Abra uma página e toque em ☆ Salvar página.", color = muted)
            saved.forEach { name -> Line("@$name", "Abrir") { insta.openProfile(name) } }
            Text("Digite o nome de uma página pública para ver a Grade, os Reels, os Destaques e os Stories separados.", color = muted)
            OutlinedButton(onClick = { insta.login() }, modifier = Modifier.fillMaxWidth()) { Text("Entrar no Instagram") }
        } else if (folder == null) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("@${insta.user}", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                TextButton(onClick = {
                    val gravou = SavedPages.toggle(insta.user)
                    val msg = when {
                        !gravou -> "Não consegui gravar a página no aparelho."
                        SavedPages.has(insta.user) -> "Página @${insta.user} salva (${SavedPages.list.size} no total)."
                        else -> "Página @${insta.user} removida das salvas."
                    }
                    Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                }) { Text(if (SavedPages.has(insta.user)) "★ Salva" else "☆ Salvar página") }
                TextButton(onClick = { insta.close() }) { Text("Trocar") }
            }
            Pills(Section.entries.map { it.label }, insta.section.ordinal) { insta.choose(Section.entries[it]) }
            if (insta.section != Section.STORIES) OutlinedTextField(
                value = insta.filter, onValueChange = { insta.filter = it }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                placeholder = { Text(if (insta.section == Section.HIGHLIGHTS) "Procurar destaque pelo nome" else "Procurar na legenda (ex.: bolo cenoura)") },
            )
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { insta.closeFolder() }) { Text("‹ Voltar") }
                Text(folder.title, Modifier.weight(1f), fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        insta.direct?.let { DirectCard(insta, it) }
        if ((folder != null && insta.direct == null) || (folder == null && insta.user.isNotEmpty() && insta.section != Section.HIGHLIGHTS && insta.section != Section.REELS)) {
            Pills(Only.entries.map { it.label }, insta.only.ordinal) { insta.only = Only.entries[it] }
        }
        insta.busy?.let {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(it, Modifier.weight(1f), color = muted)
                TextButton(onClick = { insta.cancel() }) { Text("Parar") }
            }
        }
        insta.error?.let {
            Text(it, color = MaterialTheme.colorScheme.error)
            if (insta.needLogin) Button(onClick = { insta.login() }, modifier = Modifier.fillMaxWidth()) { Text("Entrar no Instagram") }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { insta.showPage = true }, modifier = Modifier.weight(1f)) { Text("Ver a página") }
                OutlinedButton(onClick = { insta.back() }, modifier = Modifier.weight(1f)) { Text("Tentar de novo") }
            }
            TextButton(onClick = { copyReport(context, insta) }, modifier = Modifier.fillMaxWidth()) { Text("Copiar relatório") }
        }
        if (posts.isNotEmpty() && (insta.direct == null || posts.size > 1)) Row(verticalAlignment = Alignment.CenterVertically) {
            val all = if (folder == null && insta.section == Section.GRID && insta.total > 0) " de ${insta.total}" else ""
            Text("${posts.size}$all na lista · ${insta.selected.size} marcado(s)", Modifier.weight(1f), fontSize = 13.sp, color = muted)
            TextButton(onClick = { insta.selected = insta.selected + posts.associateBy { it.code } }) { Text("Marcar todos") }
        } else if (insta.direct == null && insta.busy == null && insta.error == null && insta.user.isNotEmpty() && highlights == 0) {
            Text("Nada para mostrar com esse filtro. Só procura no que já foi carregado.", color = muted)
        }
    }
}

/** Um post aberto pelo link: prévia e botões de baixar. */
@Composable
private fun DirectCard(insta: Insta, p: InstaPost) {
    val whole = insta.whole() ?: p
    val owner = p.user.ifEmpty { whole.user }
    val several = whole.media.size > 1
    val one = p.media.size <= 1
    Panel(Modifier.fillMaxWidth(), selected = true) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp)).background(MaterialTheme.colorScheme.outlineVariant)) {
                Picture(p.media.firstOrNull()?.image?.ifEmpty { null } ?: p.thumb, Modifier.fillMaxSize())
            }
            if (owner.isNotEmpty()) Text("@$owner", fontWeight = FontWeight.Bold)
            if (whole.caption.isNotBlank()) Text(whole.caption.trim(), fontSize = 13.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
            if (one) Button(onClick = { insta.downloadNow(p) }, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(if (p.hasVideo) "Baixar vídeo" else "Baixar foto", fontWeight = FontWeight.Bold)
            }
            if (several) {
                if (one) OutlinedButton(onClick = { insta.downloadNow(whole) }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Baixar os ${whole.media.size} itens do post") }
                else Button(onClick = { insta.downloadNow(whole) }, modifier = Modifier.fillMaxWidth().height(52.dp)) { Text("Baixar os ${whole.media.size} itens", fontWeight = FontWeight.Bold) }
            }
            if (p.hasVideo) OutlinedButton(onClick = { insta.downloadNow(p, audio = true) }, modifier = Modifier.fillMaxWidth().height(48.dp)) { Text("Baixar só o som") }
            if (whole.partial) {
                Text("Sem login, o Instagram pode ter mostrado só uma parte deste post.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { insta.login() }) { Text("Entrar para ver tudo") }
            }
            if (several) Text("Ou toque abaixo para marcar só alguns.", fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun Pills(names: List<String>, current: Int, onPick: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        names.forEachIndexed { i, name ->
            val m = Modifier.weight(1f).height(44.dp)
            val content: @Composable () -> Unit = { Text(name, fontSize = 13.sp, maxLines = 1, softWrap = false) }
            if (i == current) Button(onClick = { onPick(i) }, modifier = m, contentPadding = PaddingValues(2.dp)) { content() }
            else OutlinedButton(onClick = { onPick(i) }, modifier = m, contentPadding = PaddingValues(2.dp)) { content() }
        }
    }
}

@Composable
private fun Picture(url: String, modifier: Modifier) {
    val context = LocalContext.current
    val request = remember(url, context) {
        ImageRequest.Builder(context).data(url).addHeader("Referer", "https://www.instagram.com/").crossfade(true).build()
    }
    AsyncImage(model = request, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier)
}

@Composable
private fun PostCell(insta: Insta, p: InstaPost) {
    val checked = p.code in insta.selected
    val several = p.count > 1
    Box(
        Modifier.aspectRatio(0.8f).clip(RoundedCornerShape(10.dp)).background(MaterialTheme.colorScheme.outlineVariant)
            .clickable { if (several) insta.openCarousel(p) else insta.toggle(p) },
    ) {
        Picture(p.thumb, Modifier.fillMaxSize())
        if (checked) Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)))
        val tag = if (several) "${p.count} itens" else if (p.hasVideo) "▶ " + duration(p.media.firstOrNull()?.duration ?: 0) else ""
        if (tag.isNotEmpty()) Text(
            tag, color = Color.White, fontSize = 11.sp,
            modifier = Modifier.align(Alignment.TopStart).background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 2.dp),
        )
        Checkbox(checked = checked, onCheckedChange = { insta.toggle(p) }, modifier = Modifier.align(Alignment.TopEnd))
        if (p.caption.isNotBlank()) Text(
            p.caption.lineSequence().first { it.isNotBlank() }, color = Color.White, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.align(Alignment.BottomStart).fillMaxWidth().background(Color(0x99000000)).padding(horizontal = 6.dp, vertical = 3.dp),
        )
    }
}

@Composable
private fun HighlightCell(f: InstaFolder, onClick: () -> Unit) {
    Column(Modifier.clickable { onClick() }.padding(4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(60.dp)).background(MaterialTheme.colorScheme.outlineVariant)) {
            Picture(f.cover, Modifier.fillMaxSize())
        }
        Text(f.title, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}
