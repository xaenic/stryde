# Stryde on Wear OS

`:wear` is the Stryde watch app for Wear OS 3 and later: Galaxy Watch 4+, Pixel Watch and other
Wear OS watches. (Zepp/Amazfit watches use `watch-zepp/` instead.)

- **Home**: today's minutes against the active-day goal as a ring around the bezel, the streak and
  its flame, and the week's dots. Tap **Start** to begin an activity.
- **Workout**: timer, heart rate (Health Services), distance and pace when GPS is available, and
  pause/resume. Ambient mode shows a black-and-white screen without seconds. After **Finish**, a
  workout of at least a minute is saved, unless you choose **Discard**.
- **Tile**: the streak, the today ring and a **Start** button.
- **Complications**: "Stryde streak" (short text or ranged) and "Stryde today" (minutes against the goal).

## How sync works

The phone and watch use the Wearable Data Layer (Google Play services). This only works when both
apps have the **same applicationId (`com.dailyactive`) and the same signing key**, so a debug watch
build pairs only with a debug phone build, and a release build only with a release build.

| Direction | Data Layer | What |
|---|---|---|
| phone → watch | DataItem `/stryde/summary` | streak, today, the week and the enabled types (`ZeppBridgeProtocol.summary`) |
| watch → phone | DataItem `/stryde/workout/<id>` | a finished workout. The phone saves it as a Session with source `wear`, then deletes the item |
| watch → phone | Message `/stryde/refresh` | sent when the watch app opens, to ask for a fresh summary |

- A workout recorded with the phone out of reach waits in the Data Layer and is delivered when the
  two reconnect. The watch counts it toward today's ring at once.
- A new day resets the ring on the watch without the phone. If the watch hasn't synced for two
  days or more, it says so.
- Without Google Play services (some Huawei phones, de-Googled ROMs), the phone app works as before.
  There's no watch sync, and nothing else changes.
- The format is in `wear/src/main/java/com/dailyactive/wear/data/Protocol.kt` and
  `app/src/main/java/com/dailyactive/domain/WearProtocol.kt`. Both modules test the same fixture
  (`src/test/resources/wear-contract.json`), so change both files together.

## Permissions on the watch

When you start the first workout, the watch asks for these permissions:

- **Heart rate**. This is "Body sensors" on Wear OS 5 and older, and the heart-rate permission on Wear OS 6.
- **Physical activity**, used for distance and calories without GPS.
- **Location**, asked only for activities that track distance (GPS).
- **Notifications**, for the ongoing workout indicator.

The workout starts whatever you answer. Without permissions or sensors, the watch records time only.

## Build

```sh
export JAVA_HOME="/c/Program Files/Android/Android Studio/jbr"   # Git Bash
./gradlew :wear:assembleDebug      # wear/build/outputs/apk/debug/wear-debug.apk
./gradlew :wear:assembleRelease    # wear/build/outputs/apk/release/wear-release.apk (signed when keystore.properties exists)
```

Watch builds have their own version numbers in `wear/build.gradle.kts`: `versionCode` is
100000 + n, kept apart from the phone's codes. Bump it for each watch release.
`tools/release.sh` builds the watch APK too and attaches it to the GitHub release as `Stryde-Wear.apk`.

## Sideload to a watch (adb over Wi-Fi)

The watch has no USB data port, so connect adb over Wi-Fi. Keep the watch and the PC on the same
network, and keep the watch on its charger, because Wi-Fi debugging drains the battery.

1. On the watch, open **Settings → System → About → Software information** (or **Versions**) and tap
   **Software version** (or **Build number**) seven times to turn on Developer options.
2. Open **Settings → Developer options**. Turn on **ADB debugging** and **Wireless debugging**.
3. **Wear OS 3 and later (Galaxy Watch 4+, Pixel Watch)**: under **Wireless debugging**, tap
   **Pair new device**. The watch shows a pairing code and an address such as `192.168.1.50:37123`.
   ```sh
   adb pair 192.168.1.50:37123        # type the 6-digit code shown on the watch
   ```
   Then use the address shown on the main **Wireless debugging** screen (its port is different):
   ```sh
   adb connect 192.168.1.50:41235
   ```
   On older watches with only "Debug over Wi-Fi", run `adb connect <watch-ip>:5555` and accept the
   prompt on the watch.
4. Check that the watch is listed, then install. **Always name the device with `-s`**. adb may also
   list other devices on the network (such as a TV), and Stryde must not be installed on them.
   ```sh
   adb devices
   adb -s 192.168.1.50:41235 install -r Stryde-Wear.apk
   ```
   You can download `Stryde-Wear.apk` from the latest release:
   https://github.com/xaenic/stryde/releases/latest/download/Stryde-Wear.apk
5. Install the phone app from the **same kind of build** (both release, or both debug). Open Stryde
   on the phone once, then open it on the watch. The streak appears within a few seconds.
6. To add the tile, long-press the watch face or swipe to the tiles, tap **+** and pick **Stryde streak**.
   To add a complication, long-press the watch face, tap **Customize** and choose a Stryde complication for a slot.

When you're done, run `adb disconnect` and turn off **Wireless debugging** on the watch.

### Troubleshooting

- **The watch says "Open Stryde on your phone to sync"**: check that both apps come from the same
  kind of build (signing keys must match), that the watch is connected in the Galaxy Wearable or
  Pixel Watch app, and that Stryde has been opened on the phone.
- **There's no heart rate**: allow the heart-rate permission in **Settings → Apps → Stryde → Permissions**
  on the watch.
- **`INSTALL_FAILED_UPDATE_INCOMPATIBLE`**: an install signed with a different key is already on the
  watch. Uninstall it first with `adb -s <watch> uninstall com.dailyactive`. This deletes any
  workouts that haven't synced yet.
