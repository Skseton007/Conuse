/*
 * Conuse browser helper - video tools (every frame). Licensed under GNU GPL v. 2 or later (see LICENSE).
 *
 * Connects to the app only in frames that really have a video. Messages:
 *   frame -> app : video {has,playing,w,h,cur,top}, vended
 *   frame -> app : vinfo {qualities:[{id,label}], quality, captions:[{id,label}], caption}
 *   app -> frame : vset {speed,loop,audioOnly,stopAtEnd,background,hidden,saver}, vpopup {on},
 *                  vcmd {c: play|pause|toggle|back|fwd|info|quality|caption|seek, v}
 */
(function () {
  'use strict';
  var port = null;
  var current = null;
  var state = { speed: 1, loop: false, audioOnly: false, stopAtEnd: false, background: false, hidden: false, saver: false };
  var popup = null;
  var spoofed = false;

  function send(m) { try { if (port) port.postMessage(m); } catch (e) { } }

  function connect() {
    if (port) return;
    try { port = browser.runtime.connectNative('conuse'); } catch (e) { port = null; return; }
    port.onDisconnect.addListener(function () { port = null; });
    port.onMessage.addListener(function (m) {
      if (!m) return;
      if (m.t === 'vset') {
        for (var k in state) if (k in m) state[k] = m[k];
        apply();
      } else if (m.t === 'vpopup') {
        setPopup(m.on);
      } else if (m.t === 'vcmd') {
        command(m.c, m);
      }
    });
  }

  function report() {
    var v = current;
    if (!v) return;
    send({ t: 'video', has: v.isConnected, playing: !v.paused && !v.ended, w: v.videoWidth, h: v.videoHeight, cur: v.currentTime || 0, top: window === window.top });
  }

  function apply() {
    var v = current;
    if (state.background) keepVisible();
    if (!v) return;
    updateLock();
    if (v.playbackRate !== state.speed) v.playbackRate = state.speed;
    if (state.loop) { v.loop = true; v.setAttribute('data-conuse-loop', '1'); }
    else if (v.hasAttribute('data-conuse-loop')) { v.loop = false; v.removeAttribute('data-conuse-loop'); }
    audioOnly(v);
    capQuality();
  }

  // "Save mobile data": YouTube picks its own quality up to 480p; a quality picked by hand always wins
  var capped = false, cappedFor = '', picked = false;
  function capQuality() {
    if (state.audioOnly || aoHeld || picked || (!state.saver && !capped)) return;
    if (state.saver && capped && cappedFor === location.href) return; // once per video
    var p = ytPlayer();
    if (!p || !p.setPlaybackQualityRange) return;
    try {
      if (state.saver) p.setPlaybackQualityRange('tiny', 'large'); else p.setPlaybackQualityRange('auto', 'auto');
      capped = state.saver;
      cappedFor = location.href;
    } catch (e) { }
  }

  // audio only: black out the picture and ask players that allow it (YouTube) for the smallest stream
  function audioOnly(v) {
    var want = state.audioOnly;
    var has = v.hasAttribute('data-conuse-audio');
    if (want) {
      v.style.setProperty('opacity', '0', 'important');
      v.setAttribute('data-conuse-audio', '1');
    } else if (has) {
      v.style.removeProperty('opacity');
      v.removeAttribute('data-conuse-audio');
    }
    if ((want || has) && !aoHeld) { // the app's own sound player is on: leave the page's stream alone
      try {
        var p = window.wrappedJSObject.document.getElementById('movie_player');
        if (p && p.setPlaybackQualityRange) {
          if (want) p.setPlaybackQualityRange('tiny', 'tiny'); else p.setPlaybackQualityRange('auto', 'auto');
        }
      } catch (e) { }
    }
  }

  // background play: pages must not learn that the screen is off or another app is in front
  function keepVisible() {
    if (spoofed) return;
    spoofed = true;
    var stop = function (e) { if (state.background) e.stopImmediatePropagation(); };
    window.addEventListener('visibilitychange', stop, true);
    document.addEventListener('visibilitychange', stop, true);
    try {
      var proto = window.wrappedJSObject.Document.prototype;
      var define = function (name, value) {
        var real = Object.getOwnPropertyDescriptor(Document.prototype, name);
        var page = window.wrappedJSObject;
        var desc = new page.Object();
        desc.configurable = true;
        desc.enumerable = true;
        desc.get = exportFunction(function () {
          return state.background ? value : real.get.call(this);
        }, window);
        page.Object.defineProperty(proto, name, desc);
      };
      define('hidden', false);
      define('visibilityState', 'visible');
    } catch (e) { }
  }

  // popup player: make the video fill the page, the app then enters Picture-in-Picture
  // The popup window's buttons act on the video itself. From this script v.pause() is the browser's own
  // method, not the page's, so it works even while the page's pause is held back (below).
  function command(c, m) {
    var v = current;
    if (!v) return;
    try {
      if (c === 'play') v.play();
      else if (c === 'pause') { ourPause(); v.pause(); }
      else if (c === 'userpause') ourPause();
      else if (c === 'back') v.currentTime = Math.max(0, v.currentTime - 10);
      else if (c === 'fwd') v.currentTime = v.currentTime + 10;
      else if (c === 'seek') seekTo(v, m && m.v);
      else if (c === 'toggle') { if (v.paused) v.play(); else { ourPause(); v.pause(); } }
      else if (c === 'info') sendInfo(v);
      else if (c === 'quality') setQuality(m && m.v);
      else if (c === 'caption') setCaption(v, m && m.v);
      else if (c === 'aopause') audioHold(v, true);
      else if (c === 'aoresume') audioHold(v, false, m && m.time);
    } catch (e) { }
  }

  // Real audio only (YouTube): the app plays the sound-only stream itself; the page's video stays
  // paused (its own play() does nothing) so no picture is downloaded. On resume the video jumps to
  // where the sound was and plays again.
  var aoHeld = null;
  function aoBlockPlay(e) { if (aoHeld && e.target === aoHeld) { try { aoHeld.pause(); } catch (x) { } } }
  function audioHold(v, on, time) {
    if (on) {
      if (!aoHeld) {
        aoHeld = v;
        try { v.wrappedJSObject.play = exportFunction(function () { return window.wrappedJSObject.Promise.resolve(); }, v.wrappedJSObject); } catch (e) { }
        v.addEventListener('play', aoBlockPlay, true);
      }
      var cur = v.currentTime || 0;
      // a player reloading its stream (quality change) reads 0 for a moment: use the last real time
      if (cur < 0.5 && lastHref === location.href) cur = lastTime;
      ourPause();
      v.pause();
      send({ t: 'vpos', cur: cur, dur: v.duration || 0 });
    } else {
      var h = aoHeld || v;
      aoHeld = null;
      h.removeEventListener('play', aoBlockPlay, true);
      try { delete h.wrappedJSObject.play; } catch (e) { }
      if (typeof time === 'number' && time >= 0) h.currentTime = time;
      h.play();
    }
  }

  // Some players (YouTube) pause their video as soon as it is moved into the popup window, or when
  // the page notices it is in the background. While the popup is up, or while the browser is hidden
  // with background play on, the page's own calls to pause() on that video do nothing. Our own
  // pause (notification, popup buttons, sleep timer) uses the browser's method and still works.
  var held = null;
  function updateLock() {
    var v = current;
    var want = v && (popup !== null || (state.background && state.hidden));
    try {
      if (held && (!want || held !== v)) {
        delete held.wrappedJSObject.pause;
        held.removeAttribute('data-conuse-hold');
        held = null;
      }
      if (want && !held) {
        hookProto();
        v.wrappedJSObject.pause = exportFunction(function () { }, v.wrappedJSObject);
        v.setAttribute('data-conuse-hold', '1');
        held = v;
      }
    } catch (e) { }
  }

  // players that call HTMLMediaElement.prototype.pause.call(video) skip the element's own pause:
  // hold that path too (our own v.pause() from this script is the browser's method, never this one)
  var protoHooked = false;
  function hookProto() {
    if (protoHooked) return;
    protoHooked = true;
    try {
      var P = window.wrappedJSObject.HTMLMediaElement.prototype;
      var orig = P.pause;
      P.pause = exportFunction(function () {
        try { if (this && this.hasAttribute && this.hasAttribute('data-conuse-hold')) return; } catch (e) { }
        return orig.call(this);
      }, window);
    } catch (e) { }
  }

  // Watchdog (background play): while the browser is hidden, a pause that the user did not ask for
  // (some players pause with a pristine pause() taken from another frame, which the lock above can't
  // reach) is undone at once. The user's pauses (notification, popup buttons, sheet, sleep timer)
  // first send 'userpause', so they stay.
  var ourPauseUntil = 0;
  function ourPause() { ourPauseUntil = Date.now() + 3000; }
  document.addEventListener('pause', function (e) {
    var v = e.target;
    if (v !== current || aoHeld === v || v.ended) return;
    var hidden = state.background && state.hidden;
    var ours = Date.now() < ourPauseUntil;
    if (hidden) send({ t: 'vlog', m: ours ? 'paused by user' : 'paused by page while hidden, resuming' });
    if (!hidden || ours) return;
    setTimeout(function () {
      if (state.background && state.hidden && v.paused && !v.ended && Date.now() >= ourPauseUntil) {
        try { var p = v.play(); if (p && p.catch) p.catch(function (x) { send({ t: 'vlog', m: 'resume refused: ' + x }); }); } catch (x) { }
      }
    }, 60);
  }, true);
  document.addEventListener('emptied', function (e) {
    if (e.target === current && state.hidden) send({ t: 'vlog', m: 'video emptied while hidden' });
  }, true);
  document.addEventListener('error', function (e) {
    if (e.target === current && state.hidden) send({ t: 'vlog', m: 'video error while hidden' });
  }, true);

  // a frozen tab was opened again: go on where the video was (unless the site already did)
  function seekTo(v, t) {
    if (!(t > 0)) return;
    var go = function () {
      if (Math.abs(v.currentTime - t) > 3 && (!v.duration || t < v.duration - 3)) v.currentTime = t;
    };
    if (v.readyState >= 1) go(); else v.addEventListener('loadedmetadata', go, { once: true });
  }

  // ---- quality and captions ----
  var QLABEL = { highres: '4320p', hd2880: '2880p', hd2160: '2160p (4K)', hd1440: '1440p', hd1080: '1080p',
    hd720: '720p', large: '480p', medium: '360p', small: '240p', tiny: '144p', auto: 'Auto' };

  function ytPlayer() {
    try {
      var p = window.wrappedJSObject.document.getElementById('movie_player');
      if (p && p.getAvailableQualityLevels) return p;
    } catch (e) { }
    return null;
  }

  function list(a) { var out = []; try { for (var i = 0; i < a.length; i++) out.push(a[i]); } catch (e) { } return out; }

  function sendInfo(v) {
    var p = ytPlayer();
    var info = { t: 'vinfo', yt: !!p, qualities: [], quality: '', captions: [], caption: '' };
    if (p) {
      try {
        list(p.getAvailableQualityLevels()).forEach(function (q) {
          info.qualities.push({ id: String(q), label: QLABEL[q] || String(q) });
        });
        info.quality = String(p.getPlaybackQuality() || '');
      } catch (e) { }
      var before = null;
      try { before = p.getOption('captions', 'track'); } catch (e) { }
      var hadTrack = before && before.languageCode;
      try { if (!hadTrack) p.loadModule('captions'); } catch (e) { }
      setTimeout(function () {
        try {
          list(p.getOption('captions', 'tracklist')).forEach(function (t) {
            var name = t.displayName || t.languageName || t.languageCode;
            info.captions.push({ id: String(t.languageCode) + (t.kind === 'asr' ? '|asr' : ''), label: String(name) });
          });
          if (hadTrack) info.caption = String(before.languageCode) + (before.kind === 'asr' ? '|asr' : '');
        } catch (e) { }
        try { if (!hadTrack) p.unloadModule('captions'); } catch (e) { }
        send(info);
      }, 700);
      return;
    }
    // other sites: the video's own text tracks (no quality list there)
    list(v.textTracks).forEach(function (t, i) {
      if (t.kind !== 'subtitles' && t.kind !== 'captions') return;
      info.captions.push({ id: String(i), label: t.label || t.language || ('Track ' + (i + 1)) });
      if (t.mode === 'showing') info.caption = String(i);
    });
    send(info);
  }

  function setQuality(q) {
    var p = ytPlayer();
    if (!p || !q) return;
    picked = q !== 'auto';
    try { p.setPlaybackQualityRange(q, q); } catch (e) { }
    try { p.setPlaybackQuality(q); } catch (e) { }
  }

  function setCaption(v, id) {
    var p = ytPlayer();
    if (p) {
      try {
        if (!id) { p.setOption('captions', 'track', cloneInto({}, window)); p.unloadModule('captions'); return; }
        var parts = String(id).split('|');
        p.loadModule('captions');
        var want = null;
        list(p.getOption('captions', 'tracklist')).forEach(function (t) {
          if (String(t.languageCode) === parts[0] && ((t.kind === 'asr') === (parts[1] === 'asr'))) want = t;
        });
        p.setOption('captions', 'track', want || cloneInto({ languageCode: parts[0] }, window));
      } catch (e) { }
      return;
    }
    list(v.textTracks).forEach(function (t, i) {
      if (t.kind !== 'subtitles' && t.kind !== 'captions') return;
      t.mode = id !== '' && String(i) === String(id) ? 'showing' : 'disabled';
    });
  }

  function setPopup(on) {
    if (popup) {
      popup.el.setAttribute('style', popup.style);
      popup.el.removeAttribute('data-conuse-popup');
      popup = null;
      var s = document.getElementById('conuse-popup-style');
      if (s) s.remove();
    }
    var v = current;
    if (!on || !v) { updateLock(); return; }
    popup = { el: v, style: v.getAttribute('style') || '' };
    updateLock();
    v.setAttribute('data-conuse-popup', '1');
    var css = document.createElement('style');
    css.id = 'conuse-popup-style';
    // ancestors with transforms would trap position:fixed, so switch those off while the popup is up
    css.textContent = 'video[data-conuse-popup]{position:fixed!important;left:0!important;top:0!important;width:100vw!important;height:100vh!important;'
      + 'max-width:none!important;max-height:none!important;object-fit:contain!important;background:#000!important;z-index:2147483647!important;transform:none!important}'
      + '*:has(video[data-conuse-popup]){transform:none!important;filter:none!important;perspective:none!important;contain:none!important;z-index:2147483647!important;overflow:visible!important}';
    (document.head || document.documentElement).appendChild(css);
  }

  function track(v) {
    if (!(v instanceof HTMLVideoElement)) return;
    // keep the playing video; don't let a muted preview take over
    if (current && current !== v && !current.paused && (v.paused || v.muted)) return;
    current = v;
    connect();
    apply();
    report();
  }

  ['play', 'playing', 'pause', 'loadedmetadata', 'emptied'].forEach(function (name) {
    document.addEventListener(name, function (e) { track(e.target); }, true);
  });
  document.addEventListener('ratechange', function (e) {
    var v = e.target;
    if (v === current && state.speed !== 1 && v.playbackRate !== state.speed) v.playbackRate = state.speed;
  }, true);
  var lastTime = 0, lastHref = '';
  document.addEventListener('timeupdate', function (e) {
    var v = e.target;
    if (v === current && v.currentTime > 0.5) { lastTime = v.currentTime; lastHref = location.href; }
    if (v !== current || !state.stopAtEnd || !isFinite(v.duration)) return;
    // pause just before the end so the site never starts the next video
    if (v.duration - v.currentTime < 0.5 * Math.max(1, v.playbackRate)) {
      state.stopAtEnd = false;
      v.loop = false;
      ourPause();
      v.pause();
      send({ t: 'vended' });
    }
  }, true);
})();
