(function () {
  var IMG = /\.(jpe?g|png|webp|gif|avif|heic|bmp)(\?|#|$|:)/i;
  var MEDIA = /\.(m3u8|mpd|mp4|m4v|webm|mov|mkv|mp3|m4a|ogg|flv)(\?|#|$)/i;
  var photos = {}, media = {}, playing = {};
  function abs(u, doc) {
    try {
      var r = new URL(String(u).trim(), doc.baseURI).href;
      return /^https?:/i.test(r) ? r : null;
    } catch (e) { return null; }
  }
  function photo(u, t, w, h, doc) {
    u = u && abs(u, doc);
    if (!u || /\.svg(\?|#|$)/i.test(u)) return;
    t = (t && abs(t, doc)) || u;
    var p = photos[u];
    if (!p || p.w * p.h < w * h) photos[u] = { u: u, t: t, w: w || 0, h: h || 0 };
  }
  function video(u, doc) { u = u && abs(u, doc); if (u) media[u] = 1; }
  function best(set) {
    var top = null, size = -1;
    String(set || '').split(/,\s+|,(?=https?:|\/\/)/).forEach(function (part) {
      var m = part.trim().split(/\s+/), n = parseFloat(m[1]) || 1;
      if (m[0] && n > size) { size = n; top = { u: m[0], w: /w$/.test(m[1] || '') ? n : 0 }; }
    });
    return top;
  }
  function visit(root, doc) {
    root.querySelectorAll('*').forEach(function (el) {
      if (el.shadowRoot) visit(el.shadowRoot, doc);
      var tag = el.tagName;
      if (tag === 'IMG') {
        var w = el.naturalWidth || +el.getAttribute('width') || 0;
        var h = el.naturalHeight || +el.getAttribute('height') || 0;
        var src = el.currentSrc || el.src, pick = null, pw = w, ph = h;
        var sets = [el.getAttribute('srcset'), el.getAttribute('data-srcset')];
        if (el.parentElement && el.parentElement.tagName === 'PICTURE')
          el.parentElement.querySelectorAll('source').forEach(function (s) {
            sets.push(s.getAttribute('srcset'), s.getAttribute('data-srcset'));
          });
        sets.forEach(function (s) {
          var b = s && best(s);
          if (b && (!pick || b.w > pw)) { pick = b.u; if (b.w > w) { pw = b.w; ph = w ? Math.round(h * b.w / w) : 0; } }
        });
        Array.prototype.forEach.call(el.attributes, function (a) {
          if (/^data-/.test(a.name) && /src$|original|full|zoom|large|hi-?res|lazy/.test(a.name) && IMG.test(a.value) && !/[\s{]/.test(a.value.trim()))
            { pick = a.value; pw = ph = 0; }
        });
        var link = el.closest('a[href]');
        if (link && IMG.test(link.href)) { pick = link.href; pw = ph = 0; }
        photo(pick || src, src, pw, ph, doc);
      } else if (tag === 'VIDEO' || tag === 'AUDIO') {
        video(el.currentSrc || el.src, doc);
        var now = abs(el.currentSrc || el.src || 'x:', doc);
        if (now) playing[now] = 1;
        el.querySelectorAll('source').forEach(function (s) { video(s.src, doc); });
        if (el.poster) photo(el.poster, null, el.videoWidth || 0, el.videoHeight || 0, doc);
      } else if (tag === 'A' && IMG.test(el.href || '') && !el.querySelector('img')) {
        photo(el.href, null, 0, 0, doc);
      } else if (tag === 'IFRAME') {
        try { if (el.contentDocument) visit(el.contentDocument, el.contentDocument); } catch (e) {}
      } else {
        var bg = el.ownerDocument.defaultView && el.ownerDocument.defaultView.getComputedStyle(el).backgroundImage;
        var m = bg && /url\(["']?([^"')]+)/.exec(bg);
        if (m) photo(m[1], null, el.offsetWidth || 0, el.offsetHeight || 0, doc);
      }
    });
  }
  visit(document, document);
  function meta(n) {
    var e = document.querySelector('meta[property="' + n + '"],meta[name="' + n + '"]');
    return e && e.content;
  }
  photo(meta('og:image'), null, +meta('og:image:width') || 0, +meta('og:image:height') || 0, document);
  try {
    performance.getEntriesByType('resource').forEach(function (r) { if (MEDIA.test(r.name)) video(r.name, document); });
  } catch (e) {}
  document.querySelectorAll('script:not([src])').forEach(function (s) {
    var t = s.textContent.replace(/\\\//g, '/').replace(/\\u0026/gi, '&'), n = 0, m;
    var re = /(?:https?:)?\/\/[^\s"'<>\\()]+?\.(?:m3u8|mpd|mp4|webm)(?:\?[^\s"'<>\\()]*)?(?=["'<>\s\\()]|$)/gi;
    while ((m = re.exec(t)) && n++ < 40) video(m[0], document);
  });
  return JSON.stringify({
    title: meta('og:title') || document.title || '',
    image: meta('og:image') || '',
    photos: Object.keys(photos).map(function (k) { return photos[k]; }),
    media: Object.keys(media),
    playing: Object.keys(playing),
    hooked: window.__nd || []
  });
})()
