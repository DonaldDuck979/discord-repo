/*
 * DMod loader: runs inside Discord's page and gives mod.js a small toolkit (window.DMod).
 * The same file is used by the Android app now and the PC loader later.
 *
 * The app calls:
 *   DMod._setCss(hash, css)   swap the theme instantly (no reload)
 *   DMod._needsJs(hash)       is this mod.js version already running?
 *   DMod._begin(hash)         stop the old mod.js (runs its cleanups) before the new one starts
 *   DMod._ok() / _fail(e)     how the new mod.js went
 *   DMod._report(hash)        shows a message if mod.js couldn't start
 */
(function () {
  'use strict';
  if (window.DMod && window.DMod.version) return; // already set up on this page

  var native = window.DModNative || null;
  var sheet = null;
  var styleEl = null;
  var cssHash = '';
  var jsHash = '';
  var cleanups = [];
  var backHandlers = [];
  var state = { ok: false, error: '' };
  var toastBox = null;

  function log() {
    var msg = Array.prototype.slice.call(arguments).join(' ');
    console.log('[DMod] ' + msg);
    if (native) try { native.log(msg); } catch (e) {}
  }

  // ------------------------------------------------------------------ CSS
  // A "constructed" stylesheet isn't blocked by Discord's security rules and can be swapped in place.
  function attachSheet() {
    if (sheet && document.adoptedStyleSheets.indexOf(sheet) === -1) {
      document.adoptedStyleSheets = document.adoptedStyleSheets.concat([sheet]);
    }
  }

  function applyCss(css) {
    try {
      if (!sheet) sheet = new CSSStyleSheet();
      sheet.replaceSync(css);
      attachSheet();
      return;
    } catch (e) {
      log('constructed stylesheet failed, using <style>: ' + e);
    }
    if (!styleEl) {
      styleEl = document.createElement('style');
      styleEl.id = 'dmod-css';
      (document.head || document.documentElement).appendChild(styleEl);
    }
    styleEl.textContent = css;
  }

  // If something replaces the page's stylesheet list, put ours back.
  setInterval(function () { try { attachSheet(); } catch (e) {} }, 3000);

  // ------------------------------------------------------------------ toasts
  function toast(text, ms) {
    try {
      if (!toastBox || !toastBox.isConnected) {
        toastBox = document.createElement('div');
        toastBox.id = 'dmod-toasts';
        toastBox.style.cssText = 'position:fixed;left:50%;bottom:110px;transform:translateX(-50%);' +
          'z-index:2147483647;display:flex;flex-direction:column;gap:8px;align-items:center;pointer-events:none';
        (document.body || document.documentElement).appendChild(toastBox);
      }
      var t = document.createElement('div');
      t.textContent = String(text);
      t.style.cssText = 'background:rgba(20,20,24,.92);color:#fff;font:500 14px/1.3 sans-serif;' +
        'padding:10px 14px;border-radius:10px;box-shadow:0 4px 16px rgba(0,0,0,.4);max-width:80vw;' +
        'transition:opacity .3s;opacity:1';
      toastBox.appendChild(t);
      setTimeout(function () { t.style.opacity = '0'; }, ms || 2500);
      setTimeout(function () { t.remove(); }, (ms || 2500) + 400);
    } catch (e) {
      log('toast failed: ' + e);
    }
  }

  // ------------------------------------------------------------------ viewport (phone only)
  var viewportOriginal = null;
  var viewportCleanupSet = false;

  function viewportMeta() {
    var m = document.querySelector('meta[name="viewport"]');
    if (!m) {
      m = document.createElement('meta');
      m.name = 'viewport';
      m.content = 'width=device-width, initial-scale=1';
      (document.head || document.documentElement).appendChild(m);
    }
    if (viewportOriginal === null) viewportOriginal = m.content;
    return m;
  }

  function screenWidth() {
    if (native) try { return native.screenWidthDp(); } catch (e) {}
    return window.screen.width;
  }

  /** Pretend the screen is `px` wide so the desktop layout fits. 0 puts it back to normal. */
  function setViewportWidth(px) {
    var m = viewportMeta();
    var want = viewportOriginal;
    if (px > 0) {
      var scale = Math.min(1, screenWidth() / px);
      want = 'width=' + px + ', initial-scale=' + scale.toFixed(3) + ', minimum-scale=' + scale.toFixed(3);
    }
    if (m.content !== want) m.content = want;
  }

  // ------------------------------------------------------------------ the toolkit mod.js uses
  var DMod = {
    version: 2,
    platform: native ? 'android' : 'desktop',

    log: log,
    toast: toast,

    /** Run `fn` when this version of mod.js is replaced. */
    onCleanup: function (fn) { cleanups.push(fn); },

    /** setInterval that stops by itself when mod.js is replaced. */
    interval: function (fn, ms) {
      var id = setInterval(function () { try { fn(); } catch (e) { log('interval error: ' + e); } }, ms);
      cleanups.push(function () { clearInterval(id); });
      return id;
    },

    /** setTimeout that's cancelled if mod.js is replaced first. */
    timeout: function (fn, ms) {
      var cancel = function () { clearTimeout(id); };
      var id = setTimeout(function () {
        var i = cleanups.indexOf(cancel);
        if (i !== -1) cleanups.splice(i, 1);
        try { fn(); } catch (e) { log('timeout error: ' + e); }
      }, ms);
      cleanups.push(cancel);
      return id;
    },

    /**
     * Back button (phone). fn returns true if it dealt with it, 'exit' to leave the app,
     * or false to let the app do its normal thing. Newest handler is asked first.
     */
    onBack: function (fn) {
      backHandlers.push(fn);
      cleanups.push(function () {
        var i = backHandlers.indexOf(fn);
        if (i !== -1) backHandlers.splice(i, 1);
      });
    },

    /** addEventListener that's removed when mod.js is replaced. */
    on: function (target, event, fn, opts) {
      target.addEventListener(event, fn, opts);
      cleanups.push(function () { target.removeEventListener(event, fn, opts); });
    },

    /** Watch the page for changes (Discord redraws a lot). Calls fn at most once per frame. */
    observe: function (fn, target) {
      var queued = false;
      var obs = new MutationObserver(function () {
        if (queued) return;
        queued = true;
        requestAnimationFrame(function () {
          queued = false;
          try { fn(); } catch (e) { log('observe error: ' + e); }
        });
      });
      obs.observe(target || document.body || document.documentElement, { childList: true, subtree: true });
      cleanups.push(function () { obs.disconnect(); });
      return obs;
    },

    /** Add an element to the page; it's removed when mod.js is replaced. */
    add: function (el, parent) {
      (parent || document.body).appendChild(el);
      cleanups.push(function () { el.remove(); });
      return el;
    },

    /** A system notification: Android's on the phone, the browser's on PC. */
    notify: function (title, body) {
      title = String(title || '');
      body = String(body || '');
      if (native) {
        try { native.showNotification(title, body); return; } catch (e) { log('notify failed: ' + e); }
      }
      if (window.Notification && Notification.permission === 'granted') {
        new Notification(title, { body: body });
      } else {
        toast(title + (body ? ' · ' + body : ''), 4000);
      }
    },

    isPortrait: function () {
      try { return screen.orientation.type.indexOf('portrait') === 0; } catch (e) {}
      return window.innerHeight >= window.innerWidth;
    },

    setViewportWidth: function (px) {
      setViewportWidth(px);
      if (!viewportCleanupSet) {
        viewportCleanupSet = true;
        cleanups.push(function () { viewportCleanupSet = false; setViewportWidth(0); });
      }
    },

    // ---------------------------------------------------------------- for the app
    _setCss: function (hash, css) {
      if (hash === cssHash) return;
      cssHash = hash;
      applyCss(css);
    },
    _needsJs: function (hash) { return hash !== jsHash; },
    _begin: function (hash) {
      while (cleanups.length) {
        var fn = cleanups.pop();
        try { fn(); } catch (e) { log('cleanup error: ' + e); }
      }
      jsHash = hash;
      state.ok = false;
      state.error = '';
    },
    _ok: function () { state.ok = true; },
    _fail: function (e) {
      state.ok = false;
      state.error = String((e && e.stack) || e);
      log('mod.js crashed: ' + state.error);
    },
    _report: function (hash) {
      if (jsHash !== hash) {
        toast('mod.js has a mistake in it (syntax error). Still running the last version that worked.', 6000);
      } else if (!state.ok) {
        toast('mod.js crashed: ' + state.error.split('\n')[0], 6000);
      }
    },
    _back: function () {
      for (var i = backHandlers.length - 1; i >= 0; i--) {
        try {
          var r = backHandlers[i]();
          if (r === 'exit') return 'exit';
          if (r) return 'handled';
        } catch (e) { log('back handler error: ' + e); }
      }
      return 'default';
    },
    _status: function () {
      return JSON.stringify({ css: cssHash, js: jsHash, ok: state.ok, error: state.error });
    }
  };

  window.DMod = DMod;
  log('loader ready (' + DMod.platform + ')');
})();
