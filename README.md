# Discord Mod

Your own Discord, with your theme and features. On Android it's an app that shows Discord's
website (the same code the desktop app runs) and injects your mod into it. A PC version
that uses the same mod is coming next.

Edit `mod/mod.css` or `mod/mod.js` here on GitHub, commit, and every phone running the app
picks up the change within about 15 seconds, with no restart and no reinstall.

## What's in here

| Folder | What it is | How it updates |
|---|---|---|
| `mod/mod.css` | Your theme (colors, layout) | Live, about 15 s after you commit |
| `mod/mod.js` | Your features (friend alerts will go here) | Live, about 15 s after you commit |
| `loader/loader.js` | The toolkit `mod.js` uses (`DMod.*`) | New app version |
| `android/` | The Android app | New app version (one-tap install) |

## Setup

1. **Keep the repo public.** The app downloads your mod and its own updates from it without
   a password. Nothing secret is stored here (no tokens, no account details), and nobody
   will find it unless you share the link.
2. **Add the signing secret.** In the repo: *Settings › Secrets and variables › Actions ›
   New repository secret*. Name it `KEYSTORE_PASSWORD`: the password of the signing key in `android/signing/`
   (Universal Hub uses the same key and password).
3. **Build it.** Go to the *Actions* tab and run *Build app update* (or push any change
   to `android/`). When it's done, there's a new release with `DiscordMod.apk`.
4. **Install it** on your phone from the release page. Android asks you to allow installs
   from your browser the first time.
5. **Sign in with your email and password.** The QR-code login won't work, because the code
   would be on the same phone you'd scan it with. Discord may email you about a new login
   from "Linux". That's this app (it presents itself as desktop Chrome).

## Using it

- **Theme:** change the colors at the top of `mod/mod.css` and commit.
- **Phone layout:** `PORTRAIT_WIDTH` in `mod/mod.js` sets how much of the desktop layout fits
  on screen when you hold the phone upright. Bigger number = more fits, smaller text.
  You can pinch to zoom.
- **Check a live update arrived:** change `VERSION` in `mod/mod.js` and commit. The app shows
  "Mod running: …" with the new name.
- **Mistakes are safe.** If `mod.js` has an error, the app tells you on screen and keeps
  running the last version that worked. A broken theme just looks wrong until you fix it.
- **App updates:** when `android/` or `loader/` changes, the app offers to install the new
  version the next time you open it.

### Writing mod.js

Use the `DMod` helpers instead of the plain browser ones, so an old version of your
mod stops cleanly when a new one arrives:

| Helper | Does |
|---|---|
| `DMod.interval(fn, ms)` / `DMod.timeout(fn, ms)` | Like setInterval / setTimeout |
| `DMod.on(target, 'event', fn)` | Like addEventListener |
| `DMod.observe(fn)` | Calls `fn` when Discord redraws something |
| `DMod.add(element)` | Adds an element to the page |
| `DMod.onCleanup(fn)` | Runs `fn` when this version is replaced |
| `DMod.notify(title, body)` | A real phone notification |
| `DMod.toast(text)` | A small message at the bottom of the screen |
| `DMod.setViewportWidth(px)` | Phone only: fit a wider layout on screen |
| `DMod.platform` | `'android'` or `'desktop'` |

## Sharing with a friend

Send them the APK from the latest release. Their app follows this repo too, so they get
your mod changes live and your app updates, same as you.

## Good to know

- Modifying Discord breaks its Terms of Service. Cosmetic changes like these aren't known
  to get people banned, but the risk isn't zero, for you or your friend.
- Discord changes its page often, so parts of `mod.css` may stop matching after an
  update. The fix is a quick edit, and it reaches everyone live.
- Notifications and voice calls keep working while the app is in the background only as
  long as Android keeps it running. Android can close it to save battery.
- The repo's Actions build only runs for app changes. Editing `mod/` doesn't build anything.
