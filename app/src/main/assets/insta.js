// Roda dentro do instagram.com, com a sessão do usuário, e anota as publicações que a própria página carrega.
// Procura pelo formato dos dados, não pelo endereço de onde vieram, porque esses endereços mudam sempre.
(function () {
  if (window.__ig) return;
  // nas telas de login e de segurança o app não lê nada: só informa em que página está
  if (/^\/(accounts|challenge|auth_platform|two_factor)/.test(location.pathname)) {
    window.__ig = { take: function () { return JSON.stringify({ path: location.pathname, ready: true, limited: false, records: [] }); },
      more: function () {}, post: function () {}, reel: function () {}, profile: function () {}, tray: function () {} };
    return;
  }
  var out = [], best_ = {}, scanned = [], limited = false;
  function str(x) { return x === undefined || x === null ? '' : String(x); }
  function pickImage(m, small) {
    var c = (m.image_versions2 && m.image_versions2.candidates) || m.display_resources || [], pick = null;
    c.forEach(function (x) {
      var u = x.url || x.src, w = x.width || x.config_width || 0;
      if (!u) return;
      if (!pick || (small ? (w >= 240 && (w < pick.w || pick.w < 240)) : w > pick.w)) pick = { u: u, w: w };
    });
    return pick ? pick.u : str(m.display_url || m.display_uri || m.thumbnail_src);
  }
  function pickVideo(m) {
    var pick = null;
    (m.video_versions || []).forEach(function (x) { if (x.url && (!pick || (x.width || 0) > pick.w)) pick = { u: x.url, w: x.width || 0 }; });
    return pick ? pick.u : str(m.video_url);
  }
  function media(m) {
    var v = pickVideo(m);
    return { i: str(m.pk || m.id), u: pickImage(m, false), t: pickImage(m, true), v: v,
      s: !!(v || m.media_type === 2 || m.is_video), d: Math.round(m.video_duration || 0) };
  }
  function caption(m) {
    var e = m.edge_media_to_caption && m.edge_media_to_caption.edges;
    return str((m.caption && (m.caption.text || (typeof m.caption === 'string' && m.caption))) || (e && e[0] && e[0].node && e[0].node.text)).slice(0, 1500);
  }
  function emit(key, score, rec) {
    if (best_[key] >= score) return;
    best_[key] = score;
    rec.p = location.pathname;
    out.push(rec);
  }
  function isMedia(o) { return !!(o.image_versions2 || o.carousel_media || o.video_versions || o.display_url || o.display_uri || o.edge_sidecar_to_children); }
  function record(m, kind) {
    var kids = m.carousel_media || (m.edge_sidecar_to_children && m.edge_sidecar_to_children.edges.map(function (e) { return e.node; }));
    var list = (kids && kids.length ? kids : [m]).map(media).filter(function (x) { return x.u || x.v; });
    var owner = m.user || m.owner || {}, count = Math.max(m.carousel_media_count || 0, list.length);
    return { k: kind, code: str(m.code || m.shortcode || m.pk || m.id), user: str(owner.username), pk: str(owner.pk || owner.id),
      co: (m.coauthor_producers || []).map(function (x) { return str(x.username); }), c: caption(m),
      t: m.taken_at || m.taken_at_timestamp || 0, r: m.product_type === 'clips' || !!m.clips_metadata, n: count || 1, m: list };
  }
  function score(r) { return 1 + r.m.length + (r.c ? 1 : 0) + r.m.filter(function (x) { return x.v; }).length; }
  function walk(root) {
    var stack = [root], steps = 0;
    while (stack.length && steps++ < 400000) {
      var o = stack.pop();
      if (!o || typeof o !== 'object') continue;
      if (Array.isArray(o)) { for (var i = o.length - 1; i >= 0; i--) stack.push(o[i]); continue; }
      var id = str(o.id), items = Array.isArray(o.items) ? o.items : null;
      var isHighlight = /^highlight:\d+$/.test(id);
      if (isHighlight || (items && items.length && /^\d+$/.test(id) && (o.user || 'latest_reel_media' in o || 'seen' in o) && isMedia(items[0]))) {
        var cover = o.cover_media || {}, ci = cover.cropped_image_version || cover.full_image_version || {};
        var stories = (items || []).map(function (x) { return record(x, 'story'); });
        emit('f' + id, 1 + stories.length + stories.reduce(function (a, r) { return a + score(r); }, 0),
          { k: 'folder', id: id, title: str(o.title), cover: str(ci.url || cover.thumbnail_src), user: str(o.user && o.user.username), items: stories });
        continue;
      }
      if (o.username && 'is_private' in o) {
        var total = o.media_count || (o.edge_owner_to_timeline_media && o.edge_owner_to_timeline_media.count) || 0;
        emit('u' + o.username, total ? 2 : 1, { k: 'user', total: total, user: str(o.username), pk: str(o.pk || o.id), priv: o.is_private === true, name: str(o.full_name) });
      }
      // sem login, o post vem só com o número
      if (!o.code && !o.shortcode && /^\d{6,}/.test(str(o.pk || o.id)) && isMedia(o) && (o.user || o.owner || 'caption' in o)) {
        o = Object.assign({}, o, { code: codeOf(str(o.pk || o.id).split('_')[0]) });
      }
      if ((o.code || o.shortcode) && isMedia(o)) {
        var r = record(o, 'post');
        emit('p' + r.code + location.pathname, score(r), r);
        continue;
      }
      var keys = Object.keys(o);
      for (var j = keys.length - 1; j >= 0; j--) if (o[keys[j]] && typeof o[keys[j]] === 'object') stack.push(o[keys[j]]);
    }
  }
  function text(body) {
    if (!body || body.length < 40 || body.indexOf('"') < 0) return;
    body = body.replace(/^\s*for\s*\(;;\);/, '');
    if (!/^\s*[{\[]/.test(body)) return;
    try { return walk(JSON.parse(body)); } catch (e) {}
    body.split('\n').forEach(function (l) { try { if (/^\s*[{\[]/.test(l)) walk(JSON.parse(l)); } catch (e) {} });
  }
  function status(s, url) { if (s === 429 && /instagram\.com/.test(url || location.href)) limited = true; }
  var fetch_ = window.fetch;
  window.fetch = function () {
    var p = fetch_.apply(this, arguments);
    p.then(function (r) {
      status(r.status, r.url);
      if (/^(image|video|audio|font)\//.test(r.headers.get('content-type') || '') || r.type === 'opaque' || r.bodyUsed) return;
      r.clone().text().then(text, function () {});
    }, function () {});
    return p;
  };
  var open_ = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function () {
    this.addEventListener('load', function () {
      try {
        status(this.status, this.responseURL);
        if (this.responseType === '' || this.responseType === 'text') text(this.responseText);
        else if (this.responseType === 'json') walk(this.response);
        else if (this.responseType === 'arraybuffer') text(new TextDecoder().decode(this.response));
      } catch (e) {}
    });
    return open_.apply(this, arguments);
  };
  function embedded() {
    document.querySelectorAll('script[type="application/json"]').forEach(function (s) {
      if (scanned.indexOf(s) >= 0) return;
      scanned.push(s);
      text(s.textContent);
    });
  }
  // o que está desenhado na tela: serve quando a página não traz os dados em separado (comum sem login)
  function visible() {
    document.querySelectorAll('a[href*="/p/"],a[href*="/reel/"]').forEach(function (a) {
      var m = /^\/(?:([^\/]+)\/)?(p|reel)\/([\w-]+)/.exec(a.pathname), img = a.querySelector('img');
      if (!m || !img || !(img.currentSrc || img.src)) return;
      emit('p' + m[3] + location.pathname, 0.5, { k: 'post', code: m[3], user: str(m[1]), pk: '', co: [], c: str(img.alt).slice(0, 1500), t: 0,
        r: m[2] === 'reel', n: 1, m: [], th: img.currentSrc || img.src });
    });
  }
  // texto entre aspas a partir de uma posição; a aspa que fecha tem tantas barras antes quanto a que abre
  function quoted(t, at) {
    var start = at;
    while (t[start] === '\\') start++;
    if (t[start] !== '"') return '';
    for (var k = start + 1; (k = t.indexOf('"', k)) >= 0; k++) {
      var bars = 0;
      while (t[k - 1 - bars] === '\\') bars++;
      if (bars === start - at) return t.slice(start + 1, k - bars);
    }
    return '';
  }
  // página pública de incorporar (/embed/): mostra um post sem login
  function embed() {
    var m = /\/(p|reel|tv)\/([\w-]+)\/embed/.exec(location.pathname);
    if (!m) return;
    document.querySelectorAll('script:not([src])').forEach(function (s) {
      if (scanned.indexOf(s) >= 0) return;
      scanned.push(s);
      var t = s.textContent, re = /\\?"contextJSON\\?"\s*:\s*/g;
      while (re.exec(t)) {
        // texto JSON dentro de texto JSON, às vezes escapado mais de uma vez
        var body = quoted(t, re.lastIndex);
        if (!body) continue;
        for (var i = 0; i < 4; i++) {
          try { walk(JSON.parse(body)); break; } catch (e) {}
          try { body = JSON.parse('"' + body + '"'); } catch (e) { break; }
        }
      }
    });
    var img = document.querySelector('img.EmbeddedMediaImage'), v = document.querySelector('video'), src = v && (v.currentSrc || v.src);
    if (!img && !/^https:/.test(src || '')) return;
    var pick = img ? (img.currentSrc || img.src) : '', w = 0;
    String((img && img.srcset) || '').split(/,\s+/).forEach(function (x) { var a = x.trim().split(/\s+/), n = parseInt(a[1]) || 0; if (a[0] && n > w) { w = n; pick = a[0]; } });
    var name = document.querySelector('.UsernameText,.CaptionUsername'), cap = document.querySelector('.Caption');
    var video = /^https:/.test(src || '') ? src : '', reel = m[1] === 'reel' || !!v;
    emit('e' + m[2] + !!video, 1, { k: 'post', code: m[2], user: str(name && name.textContent).trim(), pk: '', co: [], c: str(cap && cap.innerText).slice(0, 1500), t: 0,
      r: reel, n: 1, m: [{ i: '', u: pick, t: pick, v: video, s: reel, d: 0 }], x: true });
  }
  function codeOf(pk) {
    var abc = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_', n = BigInt(pk), s = '';
    while (n > 0) { s = abc[Number(n % BigInt(64))] + s; n = n / BigInt(64); }
    return s;
  }
  function api(path) {
    var csrf = (/csrftoken=([^;]+)/.exec(document.cookie) || [])[1] || '';
    window.fetch('/api/v1/' + path, { credentials: 'include', headers: { 'X-IG-App-ID': '936619743392459', 'X-ASBD-ID': '359341',
      'X-CSRFToken': csrf, 'X-Requested-With': 'XMLHttpRequest' } }).catch(function () {});
  }
  function number(code) {
    var abc = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_', n = BigInt(0);
    if (/^\d{15,}$/.test(code)) return code;
    code.slice(0, code.length > 28 ? code.length - 28 : code.length).split('').forEach(function (c) { n = n * BigInt(64) + BigInt(abc.indexOf(c)); });
    return n.toString();
  }
  window.__ig = {
    take: function () {
      embedded();
      embed();
      visible();
      var r = out;
      out = [];
      return JSON.stringify({ path: location.pathname, ready: document.readyState !== 'loading', limited: limited, records: r });
    },
    more: function () {
      // sobe um pouco e desce de novo: parado no fim, o Instagram não percebe que precisa carregar
      var links = document.querySelectorAll('a[href*="/p/"],a[href*="/reel/"]'), last = links[links.length - 1];
      if (links.length > 6) links[links.length - 6].scrollIntoView();
      window.scrollBy(0, -window.innerHeight);
      setTimeout(function () {
        if (last && last.isConnected) last.scrollIntoView({ block: 'end' });
        // a grade pode rolar dentro de um quadro próprio
        for (var e = last; e; e = e.parentElement) if (e.scrollHeight > e.clientHeight + 50) e.scrollTop = e.scrollHeight;
        window.scrollTo(0, document.documentElement.scrollHeight);
        window.dispatchEvent(new Event('scroll'));
      }, 250);
      return 1;
    },
    // alternativas para quando a página não entrega os dados sozinha
    post: function (code) { api('media/' + number(code) + '/info/'); return 1; },
    reel: function (id) { api('feed/reels_media/?reel_ids=' + encodeURIComponent(id)); return 1; },
    profile: function (user) { api('users/web_profile_info/?username=' + encodeURIComponent(user)); return 1; },
    tray: function (pk) { api('highlights/' + pk + '/highlights_tray/'); return 1; }
  };
})();
