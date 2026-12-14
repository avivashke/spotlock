# SpotLock — plan

An Android app that saves location points and reports a saved point as the phone's
location on demand, plus a web page that installs the app from the browser.

## 1. Why Android and not iOS

| | iOS | Android |
|---|---|---|
| App sets the phone's location | No public API. Only Xcode developer simulation over a Mac + cable. | Yes. Built-in mock location providers. |
| Install an app from a browser | No. App Store, TestFlight or EU marketplace only. | Yes. Download the APK and install it. |
| Can the fake location stay on | No | Yes. A foreground service keeps sending it. |

The iOS version of this request cannot be built. The Android version can.

## 2. The Android mock location rules

No runtime permission dialog exists for mock location. The gate is an app-op:

1. The manifest declares `android.permission.ACCESS_MOCK_LOCATION`. This only makes
   the app eligible to appear in the picker. It is never granted.
2. The user turns on Developer options and picks this app in
   **Settings → Developer options → Select mock location app**.
3. Android records `AppOpsManager.OPSTR_MOCK_LOCATION = MODE_ALLOWED` for the package.
4. Every `addTestProvider` / `setTestProviderLocation` call checks that app-op. If the
   app is not selected, the call throws `SecurityException`.

One app at a time can be selected.

## 3. What the app does

1. **Map screen** — OpenStreetMap tiles in a WebView with Leaflet. Tap the map, or
   search a place name, then press Save and give the spot a name.
2. **Favorites screen** — the saved list. Each row shows the name and coordinates.
   Press a row to make it the active point.
3. **Setup screen** — live check of whether this app is the selected mock location app,
   with the exact steps and a button that opens Developer options, a battery exemption
   button, and the remote control switch with its code.
4. **Remote control** — an optional foreground service sends the spot list to a Cloudflare
   relay every three seconds and reads back commands. A browser page on any phone, iOS
   included, can then add a spot, press a spot or stop.

Pressing an active point starts a foreground service. The service adds test providers
for `gps` and `network`, then pushes the same coordinate once per second with a fresh
monotonic timestamp, because the fused provider expects increasing timestamps. The
location holds while the app is in the background and while the phone moves.

## 4. Honest limits

- Every injected location has `Location.isMock() == true`. Any app can check that flag
  and reject the location. Banks, delivery apps and games commonly do.
- Using this to mislead a service can break that service's terms of use. That is on the
  user, not the app.
- The mock survives backgrounding, but the service stops if the user force-stops the app
  or reboots the phone. The app must be opened again.
- Google Play has removed mock location apps before. This app is distributed as an APK
  from a web page, not through Play, so it does not compete with Play policy.
- Developer options must be on. This cannot be avoided.
- Many Android builds stop a background service after some minutes. The app asks for a
  battery optimization exemption, but the user can refuse it, and some vendors still stop
  the app.
- Remote control adds a relay in the middle. The phone must have a network connection, an
  order takes up to three seconds to arrive, and the pairing code is the only key. A phone
  that is offline, force-stopped or rebooted ignores orders until it is opened again.

## 5. Stack

- Kotlin, Jetpack Compose, single Activity.
- `LocationManager` test providers. No Play Services dependency.
- Leaflet + OpenStreetMap in a WebView for the picker. No map API key.
- `SharedPreferences` + `org.json` for storage. No database.
- `HttpURLConnection` + `org.json` for the relay link. No networking library.
- Cloudflare Worker + one Durable Object per pairing code for the relay. No account, no
  database to manage: the object holds the spot list and the command queue.
- minSdk 26, target/compile SDK 35.
- No backend. No account. No analytics.

## 6. Build and release

There is no Android SDK or JDK on the build machine, so the APK is built on GitHub
Actions:

1. Push to `main`.
2. The workflow installs JDK 17 and the Android SDK, runs `./gradlew assembleDebug`, and
   attaches `spotlock.apk` to a GitHub release tagged `v1.0.0`. The Gradle wrapper is
   pinned to 8.11.1 with a SHA-256 checksum, so a local build uses the same Gradle.
3. The Cloudflare Pages download page links to
   `https://github.com/OWNER/REPO/releases/latest/download/app-debug.apk`.

A debug-signed APK installs by sideloading without Play.

## 7. Deploy

- `web/` is a static site. Cloudflare Pages serves it.
- Bind a custom domain later in the Cloudflare dashboard if wanted.

## 8. Test plan

On a real Android phone:

1. Open the page, download the APK, allow "install unknown apps", install.
2. Turn on Developer options, select SpotLock as the mock location app.
3. Open SpotLock. The setup screen must show a green check.
4. Search "Eiffel Tower", save it as a spot.
5. Press the spot. A notification appears and the row shows Active.
6. Open Google Maps. The blue dot must sit at the Eiffel Tower.
7. Move the phone. The dot must stay at the Eiffel Tower.
8. Press Stop. The dot returns to the real position.
9. Setup → **Allow background running** → allow. The card must turn green.
10. Setup → **Create a code**, then **Turn on remote control**.
11. On the iPhone, open `https://spotlock.pages.dev/remote.html`, enter the code, press
    Connect. The page must say the phone is connected within a few seconds.
12. Press **Go** on a spot. The Android phone must start holding that location, and the
    iPhone must show the spot as active.
13. Tap the map on the iPhone, name the spot, press Save. The spot must appear in the
    Android app's Favorites list.
14. Press **Delete** on a spot. It must leave both lists.
15. Lock the Android phone for ten minutes, then send an order from the iPhone. If the
    order does not arrive, the phone killed the app: check the battery setting again.
