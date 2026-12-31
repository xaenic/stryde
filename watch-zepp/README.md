# Stryde for Zepp OS watches

A Zepp OS mini-app for the **Amazfit Bip 6** and other Zepp OS watches. It shows today's active
minutes against your goal, your streak and the week, and records workouts (timer, heart rate, GPS
distance). Finished workouts wait on the watch until they're synced to the Stryde Android app.

| | |
|---|---|
| Target | Amazfit Bip 6: Zepp OS 5.0, API_LEVEL 4.2, 390 × 450 square AMOLED, corner radius 86 ([device list](https://docs.zepp.com/docs/reference/related-resources/device-list/)) |
| Also builds for | every other Zepp OS square (`st: s`) and round (`st: r`) screen with API_LEVEL 3.0 or later. The layout scales from the screen size |
| Toolchain | `@zeppos/zeus-cli` 1.10.3, `@zeppos/zml` 0.0.50 (messaging and the Side Service fetch), `@zeppos/device-types` 4.0.0 |

## How it fits together

```
Watch (device app)          Zepp phone app                     Stryde Android app
page/home, types, workout   app-side/index.js (Side Service)   zepp/LocalBridge.kt
  this.request ───BLE───▶   this.fetch ──http://127.0.0.1:47630──▶ /v1/summary, /v1/workouts
                            setting/index.js (pairing code)    Settings → Watches
```

- **Watch.** `page/home` shows the goal ring, the streak with a flame and the Monday-first week
  dots, in the Stryde palette (bg `#0A0D0C`, volt `#C4F24A`, sunrise `#FF8A3D`). **Start workout**
  lists your Stryde activities (from the last sync, or defaults before it). `page/workout` runs the
  timer, heart rate (`@zos/sensor` `HeartRate.onCurrentChange`) and, for activities with a distance,
  GPS distance (`@zos/sensor` `Geolocation`). It has Pause/Resume and a two-tap Stop to save.
  Workouts under a minute are discarded. Saved workouts go into a queue in `@zos/storage`
  `LocalStorage` (at most 50). The workout in progress is saved every 10 s, so a crash costs only
  the last few seconds. Leaving the page mid-workout saves it.
- **Sync.** The watch always starts the exchange (the phone can't reach it first). On opening the
  app, after each workout and when you tap the status line, it sends `stryde.sync` with the queue.
  The Side Service posts the workouts to Stryde and fetches the summary. Workouts Stryde confirms
  are removed from the queue; the rest stay until next time.
- **Stryde.** Turning on Settings → Watches → Zepp watch starts a loopback-only HTTP server
  (127.0.0.1:47630) and shows an 8-character pairing code. Every request must carry
  `Authorization: Bearer <code>`. Workouts are saved as Sessions with `source = "zepp"`, and a
  workout that's sent twice is saved once.
- **Settings App** (Zepp app → your watch → Stryde → Settings): enter the pairing code, then tap
  *Test connection*.

## Build

Needs Node.js 14 or later (tested with 22).

```sh
cd watch-zepp
npm install          # zeus-cli, zml and the type definitions, all pinned in package.json
npm test             # node --test: the pure logic in shared/
npm run build        # writes dist/<appId>-Stryde-<version>-<time>.zab
```

The build makes one package per screen and chip. The .zab includes 390x450 square builds for
the Bip 6. The npm build and preview scripts transpile ZML's class fields before Zeus compiles
the watch scripts to bytecode. `python tools/make_assets.py` (Pillow) redraws the PNGs in `assets/`.

## Install on your own watch (Developer Mode)

1. Turn on Developer Mode in the Zepp app: **Profile → Settings → About**, then tap the Zepp
   icon 7 times until a pop-up appears ([Zepp App docs](https://docs.zepp.com/docs/guides/tools/zepp-app/)).
2. On the PC, run `npx zeus login` with your Zepp account, then run
   `npm run preview -- --target "Amazfit Bip 6"` in `watch-zepp/`. Zeus prints a QR code.
3. In the Zepp app, open **Profile → Developer Mode** (the CLI docs give the path as Profile →
   your watch → scroll to the bottom → Developer Mode), tap **Scan** and scan the QR code. The app
   installs on the watch over Bluetooth.
4. In Stryde: **Settings → Watches → Zepp watch** on. Note the code.
5. In the Zepp app: your watch → **App settings / Stryde → Settings**, enter the code, and tap
   *Test connection*. It should say "Connected to Stryde".
6. Open Stryde on the watch. The status line at the bottom says "Synced HH:MM".

`npx zeus dev` runs the app in the Zepp OS Simulator (a separate download) if you want to try the
watch UI without a watch.

## Publish to the Zepp App Store

1. Sign up as a developer at [console.zepp.com](https://console.zepp.com/) with your Zepp account.
2. **Create App** (type: Mini Program). The console gives you an `appId`. Put it in `app.json`
   (`app.appId`; 1099917 is a placeholder) and rebuild. The `appId` in the package must match the
   one in the console.
3. Upload the `.zab` from `npm run build`. Fill in the release info: 240 × 240 PNG icon, 3 or more
   screenshots (360 × 360 PNG, transparent background), description, supported devices (tick Bip 6).
4. **Submit for Approval**. Review usually takes 1–5 working days. If it's rejected, fix it and use
   *Edit*. Use *Version Upgrade* for later releases, with a higher `version.code` in `app.json`.

Source: [Zepp distribution docs](https://docs.zepp.com/docs/distribute/).

## What's verified, and what needs a real watch

Verified here:
- `npm run build` succeeds and the .zab contains 390x450 square packages (NXP, APOLLO, ZPS chips) next
  to the round ones.
- The pure logic (`shared/core.js`, `shared/bridge.js`) passes `npm test`: timer and pause maths,
  GPS jitter and glitch filtering, heart-rate averages, the queue, summary validation, and the sync
  protocol against a fake fetch.
- The Kotlin bridge is unit-tested in `:app`: the code check, lockout, payload parsing, loopback-only
  binding and a real HTTP round trip.

Needs on-device testing (no watch was available while building this):
- **The Side Service reaching `http://127.0.0.1` on the phone.** The fetch API docs list no URL
  restrictions and don't mention localhost or plain http. ZML's own sample server
  (`examples/test-server.mjs`) is plain http. The request comes from the Zepp app's process, and
  Android shares loopback between apps, so it should reach Stryde. But it's untested, and the Zepp
  app's own network-security config could block cleartext. **If it's blocked:** record workouts
  with the watch's built-in Workout app instead. They reach Stryde through Zepp → Health Connect
  (the Health Connect import is a separate Stryde feature). The mini-app then still shows the
  goal, streak and week from its last successful sync, and keeps its own workouts queued.
- **Stryde has to be running.** The bridge lives in Stryde's process. Android keeps it while
  Stryde is open or was used recently, but may stop it later. Workouts then wait in the watch's
  queue until a sync with Stryde open.
- GPS on the Bip 6: the docs don't list per-device sensors. The page handles "no GPS", "location
  off" (API 4.0 `getEnabled`) and "searching". The Bip 6 is sold with built-in GNSS.
- Heart-rate permission prompts, screen-on during workouts (`setPageBrightTime`, renewed every
  9 minutes, plus `pauseDropWristScreenOff`) and battery use.
- Layout on the real 390 × 450 panel and on round watches. The positions are computed from
  `getDeviceInfo()` but haven't been seen on a screen.
- Whether a page lower in the stack is rebuilt when you return to it. The home page polls a storage
  counter every 2 s, so it refreshes either way.
- The workout keeps going only while the app is open. Background recording would need an App
  Service.
