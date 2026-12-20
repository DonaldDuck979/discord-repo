// Your Discord mod. Runs inside Discord on your phone (and on PC later).
// Edit this on GitHub and commit: the app loads the new version within about 15 seconds.
//
// Use the DMod helpers (DMod.interval, DMod.on, DMod.observe, DMod.add...) instead of
// setInterval/addEventListener: they clean up by themselves when a new version loads.
// If this file has a mistake, the app tells you and keeps running the last version that worked.

const VERSION = 'glass 7';     // change this and commit to see a live update arrive

// ---------------------------------------------------------------- settings
// Phone held upright: chat fills the screen and servers/channels slide in from the left.
// PORTRAIT_WIDTH: how wide the page pretends to be. Smaller = bigger text. 0 = phone's real width.
const PORTRAIT_WIDTH = 480;
const LANDSCAPE_WIDTH = 0;     // sideways: the normal desktop layout, at real size

const HIDE_STORE_LINKS = true;      // Nitro Home, Shop, Quests in the DM list
const HIDE_PROMOS = true;           // quest / game promo bars above your user panel
const HIDE_DOWNLOAD_BUTTON = true;  // "Download Apps" at the bottom of the server list
const NO_AUTO_KEYBOARD = true;      // phone: opening a chat doesn't pop up the keyboard

// ---------------------------------------------------------------- finding Discord's pieces
// Discord's class names look like "sidebar_pog62O": a name plus a code that changes now and
// then. These helpers match by the name part only, so they survive those changes.
const html = document.documentElement;
const android = DMod.platform === 'android';

function classes(el) {
  return el && el.getAttribute ? (el.getAttribute('class') || '') : '';
}
function has(el, name) {
  return new RegExp('(^|\\s)' + name + '_[A-Za-z0-9_-]{5,8}(\\s|$)').test(classes(el));
}
function find(name, root) {
  for (const el of (root || document).querySelectorAll('[class*="' + name + '_"]')) {
    if (has(el, name)) return el;
  }
  return null;
}
function up(el, name) {
  for (; el && el !== html; el = el.parentElement) if (has(el, name)) return el;
  return null;
}
function tag(el, role) {
  if (el && el.dataset.dmod !== role) el.dataset.dmod = role;
}
function hide(el) {
  if (el && !el.hasAttribute('data-dmod-hide')) el.setAttribute('data-dmod-hide', '');
}

const STORE_PATHS = /^\/(store|shop|quest-home|quests|discovery\/quests|nitro)(\/|$)/;

function scan() {
  const guilds = find('guilds');
  if (!guilds) return;
  tag(guilds, 'guilds');

  const sidebar = up(guilds, 'sidebar');
  if (sidebar) {
    tag(sidebar, 'sidebar');
    const page = Array.from(sidebar.parentElement.children).find((c) => has(c, 'page'));
    tag(page, 'page');
    tag(sidebar.parentElement, 'content');
    tag(find('panels', sidebar), 'panels');
    tag(find('sidebarList', sidebar), 'list');
    // The dim layer must sit right next to the panel, or it would cover it.
    if (scrim.nextElementSibling !== sidebar) sidebar.parentElement.insertBefore(scrim, sidebar);
  }

  const trailing = find('trailing');
  const topbar = trailing && up(trailing, 'bar');
  tag(topbar, 'topbar');
  // The ☰ button lives in the top bar, so nothing in Discord can cover it.
  if (topbar && menu.parentElement !== topbar) {
    if (getComputedStyle(topbar).position === 'static') topbar.style.position = 'relative';
    topbar.prepend(menu);
  }

  fitPage();

  if (!document.querySelector('[data-dmod="bg"]')) {
    for (const el of document.querySelectorAll('[class*="bg_"]')) {
      if (has(el, 'bg') && el.getBoundingClientRect().width >= innerWidth * 0.9) { tag(el, 'bg'); break; }
    }
  }

  if (HIDE_STORE_LINKS && sidebar) {
    for (const a of sidebar.querySelectorAll('a[href]')) {
      let path = '';
      try { path = new URL(a.href, location.href).pathname; } catch (e) {}
      if (STORE_PATHS.test(path)) hide(up(a, 'channel') || a.closest('li') || a);
    }
  }

  if (HIDE_DOWNLOAD_BUTTON) {
    for (const el of guilds.querySelectorAll('[data-list-item-id], [aria-label]')) {
      const label = (el.getAttribute('data-list-item-id') || '') + ' ' + (el.getAttribute('aria-label') || '');
      if (/download/i.test(label)) hide(up(el, 'listItem') || el);
    }
  }

  if (HIDE_PROMOS) {
    const panels = sidebar && find('panels', sidebar);
    if (panels) {
      for (const child of panels.children) {
        const isAccountOrCall = child.querySelector('[aria-label*="ute" i], [aria-label*="isconnect" i], [aria-label*="eafen" i]');
        if (!isAccountOrCall && /reward|quest/i.test(child.textContent || '')) hide(child);
      }
    }
  }
}

// ---------------------------------------------------------------- phone layout
// (Discord rewrites <html>'s class list, so the layout state is kept in data- attributes.)
let open = false;

// If Discord still keeps the panel's old space next to the chat, pin the chat to full width.
function fitPage() {
  const page = document.querySelector('[data-dmod="page"]');
  if (!page || !html.hasAttribute('data-dmod-phone') || page.dataset.dmodFix) return;
  const r = page.getBoundingClientRect();
  if (r.width > 0 && (r.left > 4 || r.right < innerWidth - 4)) page.dataset.dmodFix = 'pin';
}

// Hold the ☰ button to see what the layout looks like (send a screenshot if something's off).
function layoutReport() {
  const info = (el) => {
    if (!el) return 'missing';
    const r = el.getBoundingClientRect();
    const cs = getComputedStyle(el);
    return Math.round(r.left) + '→' + Math.round(r.right) + ' ' + cs.display + ' ' + cs.position;
  };
  const content = document.querySelector('[data-dmod="content"]');
  const cs = content && getComputedStyle(content);
  return 'width ' + innerWidth +
    ' | page ' + info(document.querySelector('[data-dmod="page"]')) +
    ' | panel ' + info(document.querySelector('[data-dmod="sidebar"]')) +
    ' | content ' + info(content) +
    (cs && cs.display === 'grid' ? ' cols ' + cs.gridTemplateColumns + ' areas ' + cs.gridTemplateAreas : '') +
    ' | fix ' + ((document.querySelector('[data-dmod="page"]') || {}).dataset || {}).dmodFix;
}

function setOpen(want) {
  open = !!want && html.hasAttribute('data-dmod-phone');
  html.toggleAttribute('data-dmod-open', open);
}

function applyMode() {
  const phone = android && DMod.isPortrait();
  if (android) DMod.setViewportWidth(phone ? PORTRAIT_WIDTH : LANDSCAPE_WIDTH);
  html.toggleAttribute('data-dmod-phone', phone);
  if (!phone) setOpen(false);
  const page = document.querySelector('[data-dmod="page"]');
  if (page) delete page.dataset.dmodFix;   // measure again in the new orientation
  setTimeout(fitPage, 400);
}

// ☰ button and the dim layer behind the open panel
const menu = document.createElement('button');
menu.id = 'dmod-menu';
menu.setAttribute('aria-label', 'Servers and channels');
menu.innerHTML = '<span></span><span></span><span></span>';
let holdTimer = 0;
let held = false;
menu.addEventListener('pointerdown', () => {
  held = false;
  holdTimer = setTimeout(() => { held = true; DMod.toast(layoutReport(), 12000); }, 700);
});
menu.addEventListener('pointerup', () => clearTimeout(holdTimer));
menu.addEventListener('pointercancel', () => clearTimeout(holdTimer));
menu.addEventListener('click', () => { if (!held) setOpen(!open); });
DMod.add(menu, document.body);

const scrim = document.createElement('div');
scrim.id = 'dmod-scrim';
scrim.addEventListener('click', () => setOpen(false));
DMod.add(scrim, document.body);

// Swipe right on the chat to open, swipe left to close.
// (Starts at least 24px in from the edge so it doesn't fight Android's back gesture.)
function scrollsSideways(el) {
  for (let i = 0; el && i < 8; i++, el = el.parentElement) {
    if (el.scrollWidth > el.clientWidth + 4) {
      const ox = getComputedStyle(el).overflowX;
      if (ox === 'auto' || ox === 'scroll') return true;
    }
  }
  return false;
}

let touch = null;
DMod.on(document, 'touchstart', (e) => {
  touch = null;
  if (!html.hasAttribute('data-dmod-phone') || e.touches.length !== 1) return;
  const t = e.touches[0];
  if (!open && t.clientX < 24) return;
  if (e.target.closest('[role="dialog"], [role="menu"], [role="slider"], input[type="range"]')) return;
  if (scrollsSideways(e.target)) return;
  touch = { x: t.clientX, y: t.clientY };
}, { passive: true, capture: true });

DMod.on(document, 'touchend', (e) => {
  if (!touch) return;
  const t = e.changedTouches[0];
  const dx = t.clientX - touch.x;
  const dy = t.clientY - touch.y;
  touch = null;
  if (Math.abs(dx) < 70 || Math.abs(dy) > Math.abs(dx) * 0.6) return;
  if (dx > 0 && !open) setOpen(true);
  else if (dx < 0 && open) setOpen(false);
}, { passive: true, capture: true });

// Picking a channel or DM in the panel closes it. Tapping a server doesn't
// (you still need to pick a channel).
let lastListTap = 0;
DMod.on(document, 'pointerdown', (e) => {
  const sidebar = document.querySelector('[data-dmod="sidebar"]');
  if (!sidebar || !sidebar.contains(e.target)) return;
  if (e.target.closest('[data-dmod="guilds"], [data-dmod="panels"]')) return;
  lastListTap = Date.now();
}, true);

let lastPath = location.pathname;
DMod.interval(() => {
  if (location.pathname === lastPath) return;
  lastPath = location.pathname;
  if (open && Date.now() - lastListTap < 2500) setOpen(false);
}, 200);

// Back button (needs app 1.3+): close popups first, then work like Discord's phone app:
// chat → back → channel list → back → leave the app.
function visible(el) {
  const r = el.getBoundingClientRect();
  return r.width > 0 && r.height > 0;
}
function pressEscape() {
  const ev = new KeyboardEvent('keydown', { key: 'Escape', code: 'Escape', bubbles: true, cancelable: true });
  Object.defineProperty(ev, 'keyCode', { get: () => 27 });
  Object.defineProperty(ev, 'which', { get: () => 27 });
  (document.activeElement || document.body).dispatchEvent(ev);
}
if (DMod.onBack) {
  DMod.onBack(() => {
    const popup = Array.from(document.querySelectorAll('[role="dialog"], [role="menu"]')).find(visible);
    if (popup) { pressEscape(); return true; }
    if (!html.hasAttribute('data-dmod-phone')) return false;
    if (!open) { setOpen(true); return true; }
    return 'exit';
  });
}

// ---------------------------------------------------------------- no pop-out windows
// The app is one window, so a pop-out would replace Discord itself. Block it even if
// something still asks for one (the buttons are hidden in mod.css).
if (android) {
  const realOpen = window.open;
  window.open = function (url, ...rest) {
    if (!url || url === 'about:blank' || /popout/i.test(String(url))) {
      DMod.toast("Pop-out windows don't work in this app");
      return null;
    }
    return realOpen.call(window, url, ...rest);
  };
  DMod.onCleanup(() => { window.open = realOpen; });
}

// ---------------------------------------------------------------- no surprise keyboard
// Discord puts the cursor in the message box whenever a chat opens, which pops up the phone
// keyboard. Skip that when it comes from opening a chat (or coming back to the app). Tapping
// the message box, Reply or Edit still opens the keyboard, since those don't change the page.
if (android && NO_AUTO_KEYBOARD) {
  let lastNav = Date.now();
  let lastBoxTap = 0;
  const navigated = () => { lastNav = Date.now(); };
  const isMessageBox = (el) =>
    !!el && el.nodeType === 1 && !!el.closest('[role="textbox"][contenteditable="true"], [contenteditable="true"][data-slate-editor]');
  const shouldBlock = () => Date.now() - lastNav < 1500 && Date.now() - lastBoxTap > 1000;

  const realPush = history.pushState;
  const realReplace = history.replaceState;
  history.pushState = function () { navigated(); return realPush.apply(this, arguments); };
  history.replaceState = function () {
    if (arguments[2] && String(arguments[2]) !== location.href) navigated();
    return realReplace.apply(this, arguments);
  };
  DMod.on(window, 'popstate', navigated);
  DMod.on(document, 'visibilitychange', () => { if (!document.hidden) navigated(); });

  DMod.on(document, 'pointerdown', (e) => { if (isMessageBox(e.target)) lastBoxTap = Date.now(); }, true);

  const realFocus = HTMLElement.prototype.focus;
  HTMLElement.prototype.focus = function () {
    if (isMessageBox(this) && shouldBlock()) return;
    return realFocus.apply(this, arguments);
  };
  // In case Discord focuses some other way.
  DMod.on(document, 'focusin', (e) => {
    if (isMessageBox(e.target) && shouldBlock()) e.target.blur();
  }, true);
  // If the keyboard was already up when the mod started, put it away.
  if (isMessageBox(document.activeElement) && Date.now() - lastBoxTap > 1000) document.activeElement.blur();

  DMod.onCleanup(() => {
    history.pushState = realPush;
    history.replaceState = realReplace;
    HTMLElement.prototype.focus = realFocus;
  });
}

// ---------------------------------------------------------------- start
applyMode();
if (screen.orientation) DMod.on(screen.orientation, 'change', applyMode);
scan();
// Discord redraws constantly; re-check at most 4 times a second.
let scanQueued = false;
DMod.observe(() => {
  if (scanQueued) return;
  scanQueued = true;
  DMod.timeout(() => { scanQueued = false; scan(); }, 250);
});

DMod.onCleanup(() => {
  html.removeAttribute('data-dmod-phone');
  html.removeAttribute('data-dmod-open');
  document.querySelectorAll('[data-dmod]').forEach((el) => el.removeAttribute('data-dmod'));
  document.querySelectorAll('[data-dmod-hide]').forEach((el) => el.removeAttribute('data-dmod-hide'));
  document.querySelectorAll('[data-dmod-fix]').forEach((el) => el.removeAttribute('data-dmod-fix'));
});

DMod.toast('Mod running: ' + VERSION);
