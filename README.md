# AmityTV for Android (launcher + WebView)

A full-screen WebView around AmityTV that registers itself as a **Home / launcher app**
(plus a normal app icon and an Android TV / Google TV entry).

## Build the APK (no Android Studio needed)
1. Create a GitHub repository and push this folder to its `main` branch.
2. Open the **Actions** tab. The *Build APK* workflow runs on push (or press **Run workflow**).
3. Download the `AmityTV-apk` artifact and install the `.apk` (`adb install -r app-release.apk`).

Or open the folder in Android Studio and run the `app` configuration.

Every build is signed with the same key (`app/amitytv.jks`), so a new APK installs
**over** the old one and keeps your playlist, guide, favorites and settings.
Do not delete the keystore, and do not uninstall before updating.

## Use as the home screen
- Menu sidebar (Left twice) -> **Set as home app**, or Android Settings -> Apps -> Default apps -> Home app.
- Menu sidebar -> **Apps** lists every installed app; OK launches it. Back returns to the menu.
- Playback stops when you leave for another app.

## How the CORS workaround works
The page requests `/proxy?url=...` from its own origin. `Proxy.kt` intercepts that request,
fetches the real URL natively (no CORS in native code, redirects and HTTP/HTTPS mixes are fine),
and returns the bytes to the page. HLS playlists are rewritten so segments use it too.
Playlists, guides and streams all go through it (Settings -> "Use local proxy" is on by default).

## Controls
D-pad / remote: arrows, OK, Back, Menu, colour keys (red/green/yellow/blue), channel +/-, Guide, Info, number keys.
Controller: D-pad/stick move, A = OK, B = Back, X = Search, Y/Start = Menu, LB/RB = page up/down, LT/RT = -12h/+12h, Select = Categories.

## Updating the interface
`app/src/main/assets/index.html` is the AmityTV page; `assets/lib/` holds hls.js and mpegts.js (bundled, works offline).
