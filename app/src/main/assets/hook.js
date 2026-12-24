// Roda antes dos scripts da página, em todos os quadros. Reconhece vídeo pelo conteúdo recebido, não pelo nome do endereço.
(function () {
  if (window.__ndHook) return;
  window.__ndHook = true;
  var seen = {}, top_ = window === window.top;
  if (top_) {
    window.__nd = [];
    window.addEventListener('message', function (e) {
      var d = e.data && e.data.__nd;
      if (d && typeof d.u === 'string' && window.__nd.length < 300) window.__nd.push({ u: d.u, k: String(d.k), r: String(d.r) });
    });
  }
  function add(u, kind) {
    try { u = new URL(u, document.baseURI).href; } catch (e) { return; }
    if (!/^https?:/.test(u) || seen[kind + u]) return;
    seen[kind + u] = 1;
    var item = { u: u, k: kind, r: location.href };
    if (top_) { if (window.__nd.length < 300) window.__nd.push(item); }
    else try { window.top.postMessage({ __nd: item }, '*'); } catch (e) {}
  }
  function text(url, body) {
    if (!body) return;
    var head = body.slice(0, 600);
    if (/^\s*#EXTM3U/.test(head)) return add(url, body.indexOf('#EXT-X-STREAM-INF') >= 0 ? 'm' : 'l');
    if (/<MPD[\s>]/.test(head)) return add(url, 'm');
    if (body.length > 3e6) return;
    var clean = body.replace(/\\\//g, '/').replace(/\\u0026/gi, '&'), n = 0, m;
    var re = /(?:https?:)?\/\/[^\s"'<>\\()]+?\.(?:m3u8|mpd|mp4|webm)(?:\?[^\s"'<>\\()]*)?(?=["'<>\s\\()]|$)/gi;
    while ((m = re.exec(clean)) && n++ < 40) add(m[0], 'j');
  }
  function bytes(url, buf) {
    if (buf.byteLength < 3e6) text(url, new TextDecoder().decode(buf.byteLength > 7 && isText(buf) ? buf : new ArrayBuffer(0)));
  }
  function isText(buf) {
    var a = new Uint8Array(buf, 0, Math.min(64, buf.byteLength));
    for (var i = 0; i < a.length; i++) if (a[i] < 9) return false;
    return true;
  }
  var fetch_ = window.fetch;
  if (fetch_) window.fetch = function () {
    var p = fetch_.apply(this, arguments);
    p.then(function (r) {
      var type = r.headers.get('content-type') || '', size = +r.headers.get('content-length') || 0;
      if (/^(image|font)\//.test(type) || size > 3e6 || r.type === 'opaque' || r.bodyUsed) return;
      if (/^(video|audio)\//.test(type) && !/mpegurl/i.test(type)) return;
      r.clone().arrayBuffer().then(function (b) { bytes(r.url, b); }, function () {});
    }, function () {});
    return p;
  };
  var open_ = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function () {
    this.addEventListener('load', function () {
      try {
        var url = this.responseURL, t = this.responseType;
        if (t === '' || t === 'text') text(url, this.responseText);
        else if (t === 'json') text(url, JSON.stringify(this.response));
        else if (t === 'arraybuffer' && this.response) bytes(url, this.response);
      } catch (e) {}
    });
    return open_.apply(this, arguments);
  };
  ['loadstart', 'loadedmetadata', 'play'].forEach(function (n) {
    document.addEventListener(n, function (e) {
      var s = e.target && (e.target.currentSrc || e.target.src);
      if (s) add(s, 'v');
    }, true);
  });
})();
