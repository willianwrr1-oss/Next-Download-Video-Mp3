package com.willian.nextdownload.engine

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** A página do Instagram aberta no app. */
interface InstaPage {
    fun load(url: String)
    suspend fun eval(script: String): String
}

enum class Section(val label: String) { GRID("Grade"), REELS("Reels"), HIGHLIGHTS("Destaques"), STORIES("Stories") }
enum class Only(val label: String) { ALL("Tudo"), VIDEO("Vídeos"), PHOTO("Fotos") }

/** Organiza uma página do Instagram por seção. Usar na thread da tela. */
class Insta(
    private val scope: CoroutineScope,
    private val loggedIn: () -> Boolean,
    private val enqueue: (List<Pair<VideoItem, Kind>>) -> Unit,
) {
    var text by mutableStateOf("")
    var user by mutableStateOf("")
    var section by mutableStateOf(Section.GRID)
    var busy by mutableStateOf<String?>(null)
    var error by mutableStateOf<String?>(null)
    var needLogin by mutableStateOf(false)
    /** Mostra a página de verdade no lugar da lista (login, avisos do Instagram). */
    var showPage by mutableStateOf(false)
    /** A página abriu e continuou vazia. */
    var blank by mutableStateOf(false)
    var filter by mutableStateOf("")
    var only by mutableStateOf(Only.ALL)
    var grid by mutableStateOf(mapOf<String, InstaPost>())
    var reels by mutableStateOf(mapOf<String, InstaPost>())
    var stories by mutableStateOf(listOf<InstaPost>())
    var highlights by mutableStateOf(mapOf<String, InstaFolder>())
    /** Post aberto por um link, com botão próprio de baixar. */
    var direct by mutableStateOf<InstaPost?>(null)
    /** Destaque, post ou carrossel aberto. */
    var folder by mutableStateOf<InstaFolder?>(null)
    var selected by mutableStateOf(mapOf<String, InstaPost>())
    var ended by mutableStateOf(setOf<Section>())

    /** Total de publicações que o perfil informa ter; 0 se não informou. */
    var total by mutableStateOf(0)

    private var page: InstaPage? = null
    private var job: Job? = null
    private var pk = ""
    private var closed = false
    private var path = ""
    private var limited = false
    private var changes = 0
    private var posts = 0
    private var current = ""
    private val loose = HashMap<String, InstaPost>()
    private val opened = HashMap<String, InstaFolder>()

    fun attach(p: InstaPage) {
        page = p
        current = ""
    }

    fun detach() {
        page = null
        cancel()
    }

    fun cancel() {
        job?.cancel()
        job = null
        busy = null
    }

    fun close() {
        cancel()
        user = ""; text = ""; error = null; folder = null; direct = null; filter = ""; only = Only.ALL
        grid = emptyMap(); reels = emptyMap(); stories = emptyList(); highlights = emptyMap()
        selected = emptyMap(); ended = emptySet(); needLogin = false; showPage = false
        pk = ""; closed = false; total = 0
        opened.clear()
    }

    fun open(input: String) {
        when (val link = parseInstaText(input)) {
            null -> error = "Escreva o nome da página (ex.: @receitas) ou cole um link do Instagram."
            is InstaLink.Profile -> openProfile(link.user, if (link.reels) Section.REELS else Section.GRID)
            is InstaLink.Post -> openPost(link.code, link.index)
            is InstaLink.Stories -> openProfile(link.user, Section.STORIES)
            is InstaLink.Highlight -> openHighlight(InstaFolder(link.id, "Destaque", "", emptyList()))
            is InstaLink.Share -> run("Abrindo o link…") {
                go(link.url)
                var target: InstaLink? = null
                gather(12) { parseInsta("https://www.instagram.com$path").also { target = it }.let { it != null && it !is InstaLink.Share } }
                val found = target
                if (found == null || found is InstaLink.Share) error = "Esse link não abriu. Copie o link de novo no Instagram."
                else scope.launch { open(address(found)) }
            }
        }
    }

    private fun address(l: InstaLink): String = "https://www.instagram.com/" + when (l) {
        is InstaLink.Profile -> l.user + if (l.reels) "/reels/" else "/"
        is InstaLink.Post -> "p/${l.code}/" + if (l.index > 0) "?img_index=${l.index}" else ""
        is InstaLink.Stories -> "stories/${l.user}/"
        is InstaLink.Highlight -> "stories/highlights/${l.id}/"
        is InstaLink.Share -> ""
    }

    fun login() {
        cancel()
        error = null
        showPage = true
        job = scope.launch {
            runCatching { go(SITE + "accounts/login/") }
            // assim que o login termina, volta sozinho para a lista
            var empty = 0
            while (showPage && !loggedIn()) {
                delay(1000)
                empty = if (page?.eval(FILLED) == "sim") 0 else empty + 1
                if (empty == 15) note("  tela de login em branco")
                blank = empty >= 15
            }
            blank = false
            if (!showPage) return@launch
            delay(1500)
            job = null
            back()
        }
    }

    /** Resumo do que a página entregou, para copiar quando algo vier vazio. */
    val report: String get() = "Conectado: ${loggedIn()}\nSeção: ${section.label}\n" + log

    private val log = StringBuffer()

    fun note(text: String) {
        if (log.length > 6000) log.setLength(0)
        log.append(text).append('\n')
    }

    /** Volta da página para a lista e tenta de novo o que faltou. */
    fun back() {
        showPage = false
        blank = false
        needLogin = false
        ended = emptySet()
        val f = folder
        when {
            user.isEmpty() && f == null -> error = null
            f != null && f.items.isEmpty() && f.id.startsWith("highlight") -> openHighlight(f)
            f != null && (f.items.isEmpty() || direct?.partial == true) -> openPost(f.id)
            f == null -> choose(section)
        }
    }

    fun openProfile(name: String, first: Section = Section.GRID) {
        if (name != user) {
            val keep = selected
            close()
            selected = keep
            user = name
        }
        text = "@$name"
        folder = null
        direct = null
        choose(first)
    }

    fun choose(s: Section) {
        section = s
        folder = null
        error = null
        val empty = when (s) {
            Section.GRID -> grid.isEmpty()
            Section.REELS -> reels.isEmpty()
            Section.HIGHLIGHTS -> highlights.isEmpty()
            Section.STORIES -> stories.isEmpty()
        }
        if (empty) load(s)
    }

    private fun home(s: Section) = when (s) {
        Section.REELS -> "https://www.instagram.com/$user/reels/"
        Section.STORIES -> "https://www.instagram.com/stories/$user/"
        else -> "https://www.instagram.com/$user/"
    }

    fun load(s: Section) = run("Abrindo ${s.label.lowercase()} de @$user…") {
        go(home(s))
        when (s) {
            Section.GRID -> if (!gather(12) { grid.isNotEmpty() }) {
                ask("profile", user)
                gather(8) { grid.isNotEmpty() }
            }
            Section.REELS -> gather(15) { reels.isNotEmpty() }
            Section.HIGHLIGHTS -> if (!gather(10) { highlights.isNotEmpty() } && pk.isNotEmpty()) {
                ask("tray", pk)
                gather(6) { highlights.isNotEmpty() }
            }
            Section.STORIES -> if (!gather(8) { stories.isNotEmpty() }) {
                if (pk.isEmpty()) {
                    go(home(Section.GRID))
                    gather(8) { pk.isNotEmpty() }
                }
                if (pk.isNotEmpty()) {
                    ask("reel", pk)
                    gather(6) { stories.isNotEmpty() }
                }
            }
        }
        val none = when (s) {
            Section.GRID -> grid.isEmpty()
            Section.REELS -> reels.isEmpty()
            Section.HIGHLIGHTS -> highlights.isEmpty()
            Section.STORIES -> stories.isEmpty()
        }
        if (none) explain(
            when (s) {
                Section.GRID -> "Não encontrei publicações em @$user. Confira o nome da página."
                Section.REELS -> "Não encontrei reels em @$user."
                Section.HIGHLIGHTS -> "Não encontrei destaques em @$user."
                Section.STORIES -> "@$user não tem stories no ar agora."
            }
        )
    }

    /** Quantas publicações da seção aberta já estão na lista. */
    fun loaded(): Int = if (section == Section.REELS) reels.size else grid.size

    /**
     * Mais [batches] blocos da seção aberta (cada bloco costuma ter 12). Só anda quando o usuário chega
     * ao fim da lista ou pede, com pausa entre os blocos.
     */
    fun more(batches: Int = 2) {
        val s = section
        run("Carregando mais…") {
            fun size() = if (s == Section.REELS) reels.size else grid.size
            var before = size()
            if (current != home(s)) {
                go(home(s))
                gather(10) { changes > 0 }
            }
            var got = 0
            var still = 0
            // blocos já conhecidos contam como avanço: ao reabrir a página, ela recomeça do início
            for (turn in 1..60) {
                if (limited || blocked() || got >= batches || still >= 3) break
                val seen = posts
                page?.eval("window.__ig&&window.__ig.more()")
                gather(6) { posts > seen }
                if (posts == seen) still++ else still = 0
                if (size() > before) {
                    before = size()
                    got++
                    busy = "Carregando mais… ${size()}" + if (total > 0 && s == Section.GRID) " de $total" else ""
                }
                delay(700)
            }
            note("  mais: $got blocos, ${size()} na lista, total $total")
            if (limited || blocked()) explain("")
            else if (still >= 3) {
                ended = ended + s
                if (!loggedIn()) {
                    needLogin = true
                    error = "Sem login, o Instagram mostra só as primeiras publicações. Entre na sua conta para ver o resto."
                }
            }
        }
    }

    /** Tenta outra vez depois de a página ter parado de entregar. */
    fun retryMore() {
        ended = ended - section
        current = ""
        more()
    }

    fun openHighlight(f: InstaFolder) {
        folder = f
        error = null
        val id = f.id.removePrefix("highlight:")
        opened["highlight:$id"]?.let {
            folder = it
            return
        }
        run("Abrindo o destaque…") {
            fun ready() = opened["highlight:$id"]?.items?.isNotEmpty() == true
            go("https://www.instagram.com/stories/highlights/$id/")
            if (!gather(7) { ready() }) {
                ask("reel", "highlight:$id")
                gather(8) { ready() }
            }
            val found = opened["highlight:$id"]
            if (found != null && found.items.isNotEmpty()) folder = found.copy(title = found.title.ifEmpty { f.title })
            else explain("Esse destaque não abriu. Tente de novo em instantes.")
        }
    }

    /** Link de um post só: mostra apenas ele, pronto para baixar. */
    fun openPost(code: String, index: Int = 0) {
        folder = InstaFolder(code, "Publicação", "", emptyList())
        direct = null
        only = Only.ALL
        error = null
        run("Abrindo a publicação…") {
            val post = resolve(code, link = true)
            if (post == null) explain("Essa publicação não abriu. Ela pode ter sido apagada ou ser de um perfil privado.")
            else {
                show(post)
                // o link aponta para uma foto do carrossel: começa por ela
                direct = post.pieces().getOrNull(index - 1)?.takeIf { post.media.size > 1 } ?: post
            }
        }
    }

    /** Troca o destaque do cartão entre uma parte do carrossel e o post inteiro. */
    fun focus(p: InstaPost) {
        direct = p
    }

    fun whole(): InstaPost? = direct?.let { loose[it.code.substringBefore('#')] }

    /** Baixa sem precisar marcar nada. */
    fun downloadNow(p: InstaPost, audio: Boolean = false) {
        val list = jobs(p).filter { !audio || it.second == Kind.VIDEO }
        enqueue(if (audio) list.map { it.first to Kind.AUDIO } else list)
    }

    /** Abre um carrossel para escolher as partes. */
    fun openCarousel(p: InstaPost) {
        if (p.complete) {
            show(p)
            return
        }
        folder = InstaFolder(p.code, "Publicação", p.thumb, emptyList())
        run("Abrindo a publicação…") { show(resolve(p.code)?.let(p::plus) ?: p) }
    }

    private fun show(p: InstaPost) {
        folder = InstaFolder(p.code, p.caption.lineSequence().firstOrNull().orEmpty().take(60).ifEmpty { "Publicação" }, p.thumb, p.pieces())
    }

    fun closeFolder() {
        cancel()
        folder = null
        direct = null
        error = null
    }

    fun toggle(p: InstaPost) {
        selected = if (p.code in selected) selected - p.code else selected + (p.code to p)
    }

    fun visible(): List<InstaPost> {
        val base = folder?.items ?: when (section) {
            Section.GRID -> grid.values.toList()
            Section.REELS -> reels.values.toList()
            Section.STORIES -> stories
            Section.HIGHLIGHTS -> emptyList()
        }
        return base.filter { p ->
            (only == Only.ALL || (if (only == Only.VIDEO) p.hasVideo else p.hasPhoto)) && (folder != null || matches(p.caption, filter))
        }
    }

    fun visibleHighlights(): List<InstaFolder> = highlights.values.filter { matches(it.title, filter) }

    fun download() {
        val chosen = selected.values.toList()
        if (chosen.isEmpty()) return
        run("Preparando os arquivos…") {
            val items = ArrayList<Pair<VideoItem, Kind>>()
            chosen.forEachIndexed { i, p ->
                var post = p
                if (!p.complete && !limited) {
                    busy = "Preparando ${i + 1} de ${chosen.size}…"
                    // sem pressa: muitos pedidos seguidos fazem o Instagram bloquear a conta por um tempo
                    if (i > 0) delay(1200)
                    val whole = resolve(p.code.substringBefore('#'), light = true)
                    if (whole != null) post = if ('#' in p.code) whole.pieces().firstOrNull { it.code == p.code } ?: p else p.plus(whole)
                }
                items += jobs(post)
            }
            selected = emptyMap()
            enqueue(items)
        }
    }

    private fun jobs(p: InstaPost): List<Pair<VideoItem, Kind>> {
        val owner = p.user.ifEmpty { user }.lowercase().ifEmpty { "instagram" }
        val dir = "Instagram/$owner"
        if (p.media.isEmpty()) return listOf(engine(p, owner, dir))
        return p.pieces().map { one ->
            val m = one.media.first()
            val name = instaName(one, owner)
            when {
                !m.isVideo -> VideoItem(m.image, name, 0, owner, m.thumb, referer = SITE, folder = dir) to Kind.PHOTO
                m.video != null -> VideoItem(m.video, name, m.duration, owner, m.thumb, referer = SITE, named = true, folder = dir) to Kind.VIDEO
                else -> engine(one, owner, dir)
            }
        }
    }

    /** Último recurso: entrega o link do post ao motor, com a sessão do usuário. */
    private fun engine(p: InstaPost, owner: String, dir: String): Pair<VideoItem, Kind> =
        VideoItem("https://www.instagram.com/p/${p.code.substringBefore('#')}/", instaName(p, owner), 0, owner, p.thumb, cookies = true, named = true, folder = dir) to Kind.VIDEO

    /** Dados completos de um post: primeiro pela consulta direta, depois abrindo a página dele. */
    private suspend fun resolve(code: String, light: Boolean = false, link: Boolean = false): InstaPost? {
        fun done() = loose[code]?.let { it.complete && !it.partial } == true
        if (done()) return loose[code]
        if (light) {
            if (current.isEmpty()) go(SITE)
            ask("post", code)
            if (gather(7) { done() }) return loose[code]
            if (limited) return loose[code]
        }
        // sem login, a página de incorporar costuma abrir onde a do post manda para o login
        val embed = "https://www.instagram.com/p/$code/embed/captioned/"
        val first = link && !loggedIn()
        if (first) {
            go(embed)
            if (gather(8) { done() } || limited) return loose[code]
        }
        go("https://www.instagram.com/p/$code/")
        if (!gather(8) { done() } && !light) {
            ask("post", code)
            gather(7) { done() }
        }
        if (!first && !limited && loose[code]?.complete != true) {
            go(embed)
            gather(8) { done() }
        }
        return loose[code]
    }

    private fun blocked() = path.startsWith("/accounts/login") || path.startsWith("/challenge") || path.startsWith("/accounts/suspended")

    private fun explain(otherwise: String) {
        val sent = path.startsWith("/accounts/login")
        needLogin = !loggedIn() || sent
        error = when {
            closed -> "@$user é um perfil privado. Este modo organiza só páginas públicas."
            limited -> "O Instagram pediu uma pausa por excesso de consultas. Espere alguns minutos antes de tentar de novo."
            path.startsWith("/challenge") || path.startsWith("/accounts/suspended") -> "O Instagram quer confirmar algo na sua conta. Toque em Ver a página e siga o que ele pedir."
            sent && loggedIn() -> "Sua sessão no Instagram venceu. Entre de novo."
            sent -> "Ao abrir essa página sem conta, o Instagram mandou para a tela de login. Ele faz isso também com perfis públicos. Entre uma vez; a sessão fica só neste aparelho."
            !loggedIn() && folder == null && (section == Section.STORIES || section == Section.HIGHLIGHTS) ->
                "O Instagram só costuma mostrar ${section.label.lowercase()} para quem está conectado, mesmo em perfis públicos."
            !loggedIn() -> "A página abriu, mas o Instagram não entregou as publicações sem login. Toque em Ver a página para conferir ou entre na sua conta."
            else -> otherwise
        }
    }

    private fun run(message: String, block: suspend () -> Unit) {
        cancel()
        limited = false
        error = null
        needLogin = false
        busy = message
        job = scope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                error = friendlyError(e.message)
            }
            busy = null
        }
    }

    private suspend fun go(url: String) {
        // a página é criada junto com a tela; pode levar um instante
        for (i in 1..50) if (page == null) delay(100)
        val p = page ?: error("A página do Instagram não abriu. Tente de novo.")
        changes = 0
        path = ""
        current = url
        note("Abrir $url")
        p.load(url)
    }

    private suspend fun ask(what: String, value: String) {
        page?.eval("window.__ig&&window.__ig.$what('${value.filter { it.isLetterOrDigit() || it in "._:-" }}')")
    }

    /** Lê o que a página carregou até [enough] valer e nada novo chegar, ou até o tempo acabar. */
    private suspend fun gather(seconds: Int, enough: () -> Boolean): Boolean {
        var calm = 0
        for (step in 1..(seconds * 1000 / STEP)) {
            delay(STEP.toLong())
            val before = changes
            read()
            if (closed || limited || blocked()) return enough()
            calm = if (changes == before) calm + 1 else 0
            if (enough() && calm >= 2) return true
        }
        return enough()
    }

    private suspend fun read() {
        val raw = page?.eval("window.__ig?window.__ig.take():''").orEmpty()
        if (!raw.startsWith("{")) return
        val batch = readBatch(raw)
        if (path != batch.path) note("  página: ${batch.path}")
        path = batch.path
        if (batch.records.isNotEmpty()) note("  recebido: ${batch.records.count { it.post != null }} posts, ${batch.records.count { it.folder != null }} destaques/stories")
        if (batch.limited && !limited) note("  aviso 429")
        limited = limited || batch.limited
        batch.records.forEach(::keep)
    }

    private fun mine(r: InstaRecord): Boolean {
        val owner = r.post!!.user.lowercase()
        return when {
            user in r.coauthors -> true
            owner.isNotEmpty() -> owner == user
            r.pk.isNotEmpty() && pk.isNotEmpty() -> r.pk == pk
            else -> true
        }
    }

    private fun keep(r: InstaRecord) {
        r.user?.let {
            if (user.isNotEmpty() && it.user == user) {
                pk = it.pk
                closed = it.closed
                if (it.total > 0) total = it.total
            }
        }
        r.post?.let { p ->
            posts++
            loose[p.code] = loose[p.code]?.plus(p) ?: p
            val whole = loose[p.code]!!
            if (p.code in grid) grid = grid + (p.code to whole)
            if (p.code in reels) reels = reels + (p.code to whole)
            if (user.isNotEmpty() && mine(r)) when (r.path.trim('/').lowercase()) {
                user -> if (p.code !in grid) grid = grid + (p.code to whole)
                "$user/reels" -> if (p.code !in reels) reels = reels + (p.code to whole.copy(reel = true))
            }
        }
        r.folder?.let { f ->
            if (f.id.startsWith("highlight:")) {
                val old = opened[f.id]
                val items = if (f.items.size >= (old?.items?.size ?: 0)) f.items else old!!.items
                opened[f.id] = InstaFolder(f.id, f.title.ifEmpty { old?.title.orEmpty() }, f.cover.ifEmpty { old?.cover.orEmpty() }, items)
                if (items.isEmpty()) opened.remove(f.id)
                if (user.isNotEmpty() && r.path.trim('/').lowercase() == user && f.title.isNotEmpty()) highlights = highlights + (f.id to f)
            } else if (user.isNotEmpty() && (r.folderUser == user || (r.folderUser.isEmpty() && f.id == pk))) {
                if (f.items.size >= stories.size) stories = f.items
            }
        }
        changes++
    }

    private companion object {
        const val SITE = "https://www.instagram.com/"
        const val STEP = 700
        const val FILLED = "(document.querySelector('input,button,[role=button],img')||(document.body&&document.body.innerText.trim().length>20))?'sim':'nao'"
    }
}
