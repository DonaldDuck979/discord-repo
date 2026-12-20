// Your Discord mod. Runs inside Discord on your phone (and on PC later).
// Edit this on GitHub and commit: the app loads the new version within about 15 seconds.
//
// Use the DMod helpers (DMod.interval, DMod.on, DMod.observe, DMod.add...) instead of
// setInterval/addEventListener: they clean up by themselves when a new version loads,
// so old and new versions never run at the same time.
//
// If this file has a mistake, the app tells you and keeps running the last version that worked.

const VERSION = 'starter 1';   // change this and commit to see a live update arrive

// ---------------------------------------------------------------- phone layout
// Discord's desktop layout is too wide for a phone held upright. This pretends the screen
// is wider and zooms out to fit. Bigger number = more fits but smaller text. 0 = no change.
// Pinch to zoom still works.
const PORTRAIT_WIDTH = 720;
const LANDSCAPE_WIDTH = 0;

if (DMod.platform === 'android') {
  const fit = () => DMod.setViewportWidth(DMod.isPortrait() ? PORTRAIT_WIDTH : LANDSCAPE_WIDTH);
  fit();
  if (screen.orientation) DMod.on(screen.orientation, 'change', fit);
}

// ---------------------------------------------------------------- hello
DMod.toast('Mod running: ' + VERSION);

// ---------------------------------------------------------------- friend alerts
// Coming next: watch chosen friends and send a notification when they come online
// or join a voice channel in a server you're in.
