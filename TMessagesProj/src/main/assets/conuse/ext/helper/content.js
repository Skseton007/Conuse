/*
 * Conuse browser helper - content script (top frame of every page).
 * Licensed under GNU GPL v. 2 or later (see LICENSE).
 *
 * Talks to the app over one native port ("conuse"). Messages are small JSON objects with a "t" type:
 *   page -> app : hello {url}, meta {url,title,icon}, reader {on,ok}, media {items}
 *   app -> page : page {css,js}, reader {}, run {js}, media {}
 * Video controls are in video.js.
 */
(function () {
  'use strict';
  if (window.__conuseHelper) return;
  window.__conuseHelper = true;

  var port = null;
  var handlers = {};
  var retries = 0;
  var pageCss = '';

  function send(msg) {
    try { if (port) port.postMessage(msg); } catch (e) { }
  }

  function connect() {
    try {
      port = browser.runtime.connectNative('conuse');
    } catch (e) {
      port = null;
      return;
    }
    port.onMessage.addListener(function (msg) {
      retries = 5;
      var h = msg && handlers[msg.t];
      if (h) {
        try { h(msg); } catch (e) { }
      }
    });
    port.onDisconnect.addListener(function () {
      port = null;
      // the app may not be listening yet (first page right after the engine starts): try again
      if (retries < 5) {
        setTimeout(connect, 400 * Math.pow(2, retries++));
      }
    });
    send({ t: 'hello', url: location.href });
  }

  // ---- page CSS / scripts chosen by the app (YouTube cleaner etc.) ----

  function keepStyle() {
    if (!pageCss) return;
    var d = document.documentElement;
    if (!d) return;
    var s = document.getElementById('conuse-page-style');
    if (!s) {
      s = document.createElement('style');
      s.id = 'conuse-page-style';
      (document.head || d).appendChild(s);
    }
    if (s.textContent !== pageCss) s.textContent = pageCss;
  }

  function run(js) {
    if (!js) return;
    try { (new Function(js))(); } catch (e) { }
  }

  handlers.page = function (m) {
    pageCss = m.css || '';
    keepStyle();
    run(m.js);
    if (pageCss && !window.__conuseStyleObserver) {
      var t = 0;
      window.__conuseStyleObserver = new MutationObserver(function () {
        if (t) return;
        t = setTimeout(function () { t = 0; keepStyle(); }, 250);
      });
      window.__conuseStyleObserver.observe(document, { childList: true, subtree: false });
      document.addEventListener('DOMContentLoaded', keepStyle);
    }
  };

  handlers.run = function (m) { run(m.js); };

  // ---- pictures, videos and sound on this page (Download media) ----

  function largestFromSrcset(set) {
    var best = '', size = -1;
    (set || '').split(/,\s+/).forEach(function (part) {
      var p = part.trim().split(/\s+/);
      var n = p[1] ? parseFloat(p[1]) : 1;
      if (p[0] && n > size) { size = n; best = p[0]; }
    });
    return best;
  }

  handlers.media = function () {
    var out = [], seen = {};
    function add(url, kind, w, h) {
      if (!url) return;
      try { url = new URL(url, location.href).href; } catch (e) { return; }
      if (!/^(https?|data):/.test(url) || seen[url] || out.length >= 150) return;
      if (url.indexOf('data:') === 0 && url.length > 3000000) return;
      seen[url] = true;
      out.push({ url: url, kind: kind, w: w || 0, h: h || 0 });
    }
    var og = document.querySelectorAll('meta[property="og:video"],meta[property="og:video:url"],meta[property="og:image"]');
    Array.prototype.forEach.call(document.querySelectorAll('video'), function (v) {
      add(v.currentSrc || v.src, 'Video', v.videoWidth, v.videoHeight);
      Array.prototype.forEach.call(v.querySelectorAll('source'), function (s) { add(s.src, 'Video', 0, 0); });
    });
    Array.prototype.forEach.call(document.querySelectorAll('audio'), function (a) {
      add(a.currentSrc || a.src, 'Audio', 0, 0);
      Array.prototype.forEach.call(a.querySelectorAll('source'), function (s) { add(s.src, 'Audio', 0, 0); });
    });
    // streams the player loaded itself (the <video> only shows a blob: address then)
    performance.getEntriesByType('resource').forEach(function (r) {
      var path = r.name.split(/[?#]/)[0].toLowerCase();
      if (/\.m3u8$/.test(path)) add(r.name, 'Stream', 0, 0);
      else if (/\.(mp4|webm|mov)$/.test(path)) add(r.name, 'Video', 0, 0);
      else if (/\.(mp3|m4a|ogg|wav|flac)$/.test(path)) add(r.name, 'Audio', 0, 0);
    });
    Array.prototype.forEach.call(og, function (m) {
      add(m.content, m.getAttribute('property') === 'og:image' ? 'Picture' : 'Video', 0, 0);
    });
    var pictures = [];
    Array.prototype.forEach.call(document.images, function (i) {
      // icons, logos and spacers
      var w = i.naturalWidth || i.width, h = i.naturalHeight || i.height;
      if (w < 100 || h < 100 || i.width < 40 || i.height < 40) return;
      var area = w * h;
      var link = i.closest && i.closest('a[href]');
      // a thumbnail that links straight to a picture file: that file is usually the original
      if (link && /^[^?#]*\.(jpe?g|png|gif|webp|avif)([?#]|$)/i.test(link.pathname || '')) {
        pictures.push({ url: link.href, w: 0, h: 0, area: area + 1 });
      }
      var big = largestFromSrcset(i.getAttribute('srcset'));
      pictures.push({ url: big || i.currentSrc || i.src, w: big ? 0 : w, h: big ? 0 : h, area: area });
    });
    pictures.sort(function (a, b) { return b.area - a.area; });
    pictures.forEach(function (p) { add(p.url, 'Picture', p.w, p.h); });
    send({ t: 'media', items: out });
  };

  // ---- site title + icon (favourites grid, add to home screen) ----

  function bestIcon() {
    var links = document.querySelectorAll('link[rel~="icon"], link[rel="apple-touch-icon"], link[rel="apple-touch-icon-precomposed"]');
    var best = null, bestSize = -1;
    for (var i = 0; i < links.length; i++) {
      var l = links[i];
      var size = 16;
      var sizes = l.getAttribute('sizes');
      if (sizes && /\d+x\d+/.test(sizes)) size = parseInt(sizes, 10);
      if (/apple-touch-icon/.test(l.rel)) size = Math.max(size, 180);
      if (/\.svg(\?|$)/i.test(l.href)) size = Math.max(size, 10);
      if (size > bestSize && l.href) { best = l.href; bestSize = size; }
    }
    return best || (location.origin + '/favicon.ico');
  }

  function reportMeta() {
    send({ t: 'meta', url: location.href, title: document.title || '', icon: bestIcon() });
  }

  // ---- reader mode (Mozilla Readability, Apache-2.0) ----

  var reader = { on: false, size: 18, theme: 'light' };

  function readerCss() {
    var themes = {
      light: ['#ffffff', '#1b1b1b', '#2f6fd6'],
      sepia: ['#f4ecd8', '#3b2f20', '#8a5a1c'],
      dark: ['#16181c', '#e6e6e6', '#7fb2ff']
    };
    var c = themes[reader.theme] || themes.light;
    return 'html,body{background:' + c[0] + '!important;color:' + c[1] + '!important;margin:0;padding:0}'
      + '#conuse-reader{max-width:720px;margin:0 auto;padding:64px 18px 48px;font:' + reader.size + 'px/1.6 Georgia,serif;word-wrap:break-word}'
      + '#conuse-reader h1{font:700 1.5em/1.25 sans-serif;margin:0 0 .3em}'
      + '#conuse-reader .by{font:.8em sans-serif;opacity:.7;margin-bottom:1.5em}'
      + '#conuse-reader img,#conuse-reader video,#conuse-reader figure{max-width:100%!important;height:auto!important}'
      + '#conuse-reader a{color:' + c[2] + '}'
      + '#conuse-reader pre{overflow:auto;white-space:pre-wrap}'
      + '#conuse-reader-bar{position:fixed;top:0;left:0;right:0;display:flex;gap:6px;justify-content:center;padding:8px;'
      + 'background:' + c[0] + ';border-bottom:1px solid rgba(128,128,128,.3);z-index:2147483647;font:14px sans-serif}'
      + '#conuse-reader-bar button{border:1px solid rgba(128,128,128,.5);background:transparent;color:' + c[1] + ';border-radius:8px;padding:6px 12px;font:14px sans-serif}';
  }

  function applyReaderStyle() {
    var s = document.getElementById('conuse-reader-style');
    if (s) s.textContent = readerCss();
  }

  function button(label, fn) {
    var b = document.createElement('button');
    b.textContent = label;
    b.addEventListener('click', fn);
    return b;
  }

  function readerOn() {
    var article;
    try {
      article = new Readability(document.cloneNode(true)).parse();
    } catch (e) {
      article = null;
    }
    if (!article || !article.content) {
      send({ t: 'reader', on: false, ok: false });
      return;
    }
    var html = document.documentElement;
    while (html.firstChild) html.removeChild(html.firstChild);
    var head = document.createElement('head');
    var meta = document.createElement('meta');
    meta.name = 'viewport';
    meta.content = 'width=device-width, initial-scale=1';
    head.appendChild(meta);
    var title = document.createElement('title');
    title.textContent = article.title || '';
    head.appendChild(title);
    var style = document.createElement('style');
    style.id = 'conuse-reader-style';
    head.appendChild(style);
    html.appendChild(head);
    var body = document.createElement('body');
    var bar = document.createElement('div');
    bar.id = 'conuse-reader-bar';
    bar.appendChild(button('A-', function () { reader.size = Math.max(12, reader.size - 2); applyReaderStyle(); }));
    bar.appendChild(button('A+', function () { reader.size = Math.min(32, reader.size + 2); applyReaderStyle(); }));
    bar.appendChild(button('Light', function () { reader.theme = 'light'; applyReaderStyle(); }));
    bar.appendChild(button('Sepia', function () { reader.theme = 'sepia'; applyReaderStyle(); }));
    bar.appendChild(button('Dark', function () { reader.theme = 'dark'; applyReaderStyle(); }));
    body.appendChild(bar);
    var box = document.createElement('div');
    box.id = 'conuse-reader';
    var h1 = document.createElement('h1');
    h1.textContent = article.title || '';
    box.appendChild(h1);
    if (article.byline || article.siteName) {
      var by = document.createElement('div');
      by.className = 'by';
      by.textContent = [article.byline, article.siteName].filter(Boolean).join(' · ');
      box.appendChild(by);
    }
    // Readability already removed scripts; parse into an inert template before inserting
    var tpl = document.createElement('template');
    tpl.innerHTML = article.content;
    var bad = tpl.content.querySelectorAll('script,iframe,object,embed,style,link');
    for (var i = 0; i < bad.length; i++) bad[i].remove();
    box.appendChild(tpl.content);
    body.appendChild(box);
    html.appendChild(body);
    applyReaderStyle();
    window.scrollTo(0, 0);
    reader.on = true;
    send({ t: 'reader', on: true, ok: true });
  }

  handlers.reader = function (m) {
    if (reader.on) {
      reader.on = false;
      send({ t: 'reader', on: false, ok: true });
      location.reload();
      return;
    }
    if (m.size) reader.size = m.size;
    if (m.theme) reader.theme = m.theme;
    if (document.readyState === 'loading') {
      document.addEventListener('DOMContentLoaded', readerOn, { once: true });
    } else {
      readerOn();
    }
  };

  // typed into a form (not a search box): the app keeps this page loaded while the user is in another app
  var editedAt = 0;
  document.addEventListener('input', function (e) {
    var t = e.target;
    if (!t || !e.isTrusted || Date.now() - editedAt < 60000) return;
    var form = t.form;
    var work = t.isContentEditable || t.tagName === 'TEXTAREA' && !(t.name === 'q') || /^(password|tel|number|email|file)$/.test(t.type || '')
      || form && form.querySelectorAll('input:not([type=hidden]):not([type=submit]):not([type=button]),select,textarea').length > 1;
    if (!work) return;
    editedAt = Date.now();
    send({ t: 'edited' });
  }, true);

  connect();
  if (document.readyState === 'loading') {
    document.addEventListener('DOMContentLoaded', reportMeta, { once: true });
  } else {
    reportMeta();
  }
  window.addEventListener('load', reportMeta, { once: true });
})();
