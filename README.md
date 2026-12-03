# Mi Back Screen

## 简体中文版

基于上游 [Mi Back Screen 2.1](https://github.com/totallynotkasai/mi-back-screen/releases/tag/v2.1) 的简体中文本地化。系统使用简体中文时，应用显示为「妙享背屏工具」。也可在 Android 的「应用语言」设置里切换简体中文和英文。

中文版使用独立包名 `com.backscreen.wallpaper.zh`，可以与上游版同时安装。若需要切换版本，先关闭原先正在运行的背屏壁纸，再开启另一个版本。

已有 Root 时，在右上角菜单点「使用 Root」，然后在 Root 管理器中允许「妙享背屏工具」。授权后可直接使用背屏，也可以沿用 Shizuku 授权方式。

在「壁纸」中点「选择图片」，选择 GIF 后开启「在背屏显示」。需要叠加时间时，打开同页「时钟」设置。

以下为上游项目说明。

Your own images, animated GIFs, a clock and your notifications on the **Xiaomi 17 Pro Max** rear display. It can also move the app you're using to the back screen with one tap, and opens Xiaomi Camera there with a swipe.

**Website:** https://totallynotkasai.github.io/mi-back-screen/
**Download:** [latest APK](https://github.com/totallynotkasai/mi-back-screen/releases/latest/download/MiBackScreen.apk)

<p align="center">
  <img src="docs/screenshots/back-wallpaper.png" width="32%" alt="The back screen: your wallpaper with the clock">
  <img src="docs/screenshots/back-notification.png" width="32%" alt="The back screen: a notification sliding in at the top">
  <img src="docs/screenshots/back-charging.png" width="32%" alt="The back screen: the charging animation at 60%">
</p>
<p align="center">
  <img src="docs/screenshots/app-wallpaper.png" width="19%" alt="The Wallpaper tab">
  <img src="docs/screenshots/app-notifications.png" width="19%" alt="The Notifications tab">
  <img src="docs/screenshots/app-battery.png" width="19%" alt="The Battery tab">
  <img src="docs/screenshots/app-mirror.png" width="19%" alt="The Mirror tab">
  <img src="docs/screenshots/app-camera.png" width="19%" alt="The Camera tab">
</p>

## Features

The Simplified Chinese build also has a Character tab with the full
[Blue Archive Wiki model catalog](https://bluearchive.wiki/wiki/Models). Search by name,
outfit, alias or pinyin, and download a model to open its offline preview. Swipe right on the
wallpaper to enter, then right again for a full-screen model. Swipe left to go back one page.
Tap to cycle through reactions, or hold and then drag to pick the character up. The app verifies each download against the
pinned [Blue Archive Models](https://github.com/lihaohong6/BlueArchiveModels) Git tree.
Chinese names and aliases use [Schale DB](https://schaledb.com/) localization data.

The viewer bundle is checked in for Android builds. To rebuild it after editing
`tools/character-viewer.js`, run `npm ci` followed by `npm run build:character` in `tools`.
To regenerate the catalog, pass the Wiki Models HTML, the pinned GitHub tree JSON, and the
Schale DB English and Chinese student JSON files to `tools/update-character-catalog.py` in
that order. The final argument is `app/src/main/assets/character/models.json`.

Choose an interaction group in the Character tab to prepare its models. Swipe right twice on the
rear screen to show the group. Swipe up or down to cycle through the group and its individual
members. Touching one member can prompt the others to respond.

The group list follows the client tables for joint victories and shared café furniture. Its source
snapshots are the [Japanese client tables](https://github.com/arisu-archive/bluearchive-data/tree/b1617a749602dacaee7fbb6587794e74c1eb1b98/ExcelDB)
and the [global victory table](https://github.com/arisu-archive/bluearchive-data/blob/c99245ef2a88a4dc872703538fb9a0ae69a06bf9/ExcelDB/CharacterVictoryInteractionExcel.json).
The six models added to complete the last three groups have individual source revisions in the
catalog. [Supplemental model snapshot](https://github.com/kotonbu/BlueArchiveModels/tree/fa32a4716f11012d594f01f42d31126abb3dd683)

Automatic lyrics are off by default. Enable them in the Character tab and grant Android
Notification access for playback state, progress and media controls. The lyrics reader uses
[HChenX’s SuperLyricApi 4.0](https://github.com/HChenX/SuperLyricApi/tree/4.0) under LGPL-2.1.
The app includes the license text. Use JDK 21 to build and change the dependency in
`superlyric/build.gradle.kts` to rebuild with a compatible replacement of the library.
The dimmed back screen holds the character's last frame by default. Wallpaper → Back screen display lets you opt into ambient animation at up to 30 fps. Android Battery Saver pauses it.
Render resolution is the same in both the lit and ambient states.

The five original tabs each have their own switch.

**Wallpaper**
- Images and looping GIFs from the photo picker, or a gallery (several images or a folder) that changes every 1 minute to 1 day, in order or shuffled. **Add images** adds to the ones you've picked; switching between them and a folder asks first.
- Fill, Fit, Stretch or actual size. With **Panning** on, images that don't fit the screen's shape glide slowly across it while the back screen is lit, and **Skip short pans** keeps nearly-fitting ones still.
- An optional clock in six styles: drag it anywhere, choose a colour and an optional background. The Dot matrix style adds palette swatches, custom RGB and a 12/24-hour choice, along with the date, a 13×13 weather icon and a battery icon that fills with the charge level. It fits beside the camera, with room for a GIF to the right, and stays on time on the dimmed back screen.
- **Back screen display:** choose how long it stays lit (5 s to 5 min), keep it fully lit while unlocked, and light it again when you pick the phone up.
- A Quick Settings tile, a home-screen widget, and schedules (e.g. off overnight). It puts itself back after anything closes it, and after a restart once Shizuku is running.

**Notifications** — new ones slide in at the top showing just the app, the sender, or the message too. Pull down for the ones you haven't cleared. While locked it follows your lock screen: just the app if that hides sensitive content, nothing if it shows no notifications. Work-profile notifications always show as on a locked phone. Do Not Disturb and Focus mode apply too.

**Battery** — plug in and the back screen plays a short charging animation with the level: **Ring**, **Edge glow** or **Minimal**, in a colour taken from the image or one you pick.

Swipe down from the middle of the rear screen for **Charging details**, or enable the automatic page in Battery.
Swipe up to return. Notifications still open from the top of the wallpaper when enabled.
The page uses the shared theme accent and offers standard or dot-matrix text, with independent toggles for each reading and the 10-minute curve.
Watts are net battery-side power from Android's current and voltage readings. Peak and average begin when the app detects the current plug-in.
Charging telemetry samples every two seconds on the lit details page. Elsewhere it follows Android battery broadcasts, with no periodic polling.

The app can check GitHub Releases from **⋮ → Check for updates**. It also checks at most once a day while the main app is opened. It verifies the new APK before opening Android's installer.
When publishing, run `python tools/update-release-manifest.py MiBackScreen-<version>.apk release-notes.md update.json` and attach `update.json` alongside the signed APK before making that release latest.

**Mirror** — **Quick Switch**, a Quick Settings tile, moves the app you're using to the back screen and back. It can show smaller or in portrait there, and Xiaomi's settings are put back when it leaves. With **Bring back when the phone locks** (on by default), an app left there comes back to the main screen once the locked phone's back screen has been dark for 5 seconds.

**Camera** — swipe left on the wallpaper and Xiaomi Camera opens on the back screen in its own back-screen mode, locked or unlocked. Cover the camera, use Xiaomi's back strip or tap the notification to close it.

There is no storage permission. Optional weather uses Internet access for [Open-Meteo](https://open-meteo.com/en/docs).

## Requirements

- Xiaomi 17 Pro Max on HyperOS 3 (Android 16)
- [Shizuku](https://shizuku.rikka.app/), running and authorised for Mi Back Screen

## Setup

1. Install and start Shizuku (wireless debugging or ADB).
2. Install the APK, open Mi Back Screen and tap **Allow access**. Until Shizuku is ready, a banner says what's missing, with **Get Shizuku** or **Open Shizuku**. If you refused once and Shizuku won't ask again, switch Mi Back Screen on in Shizuku's **Authorized apps**.
3. Pick images (or a folder) and turn on **Show on back screen**.
4. If the app shows **Setup needed**, allow alarms, and in Settings → Apps → Mi Back Screen turn on **Autostart** and set **Battery saver** to **No restrictions**.
5. Turn on what you want on the other tabs. Shizuku grants Notification access in the same tap; without it, Android blocks that for sideloaded apps until you open App info → ⋮ → **Allow restricted settings**. For Quick Switch, also add its tile to Quick Settings.

## Good to know

- **A dimmed back screen takes no touches.** Double-tap it to light it, then swipe.
- **Lying on its back,** the back screen switches off, and after a while Xiaomi leaves it off when you pick the phone up. **Light up when you pick it up** (on by default) fixes that while the phone is unlocked.
- **Before uninstalling,** bring back any app on the back screen and set **Stays lit for** to **As set**. Both change Xiaomi's own settings, and uninstalling can't put them back.
- **The "Mi Back Screen is on" notification** is required by Android for background work. **Hide** on it turns it off for good; the app carries on as before.
- **Apps on the back screen:** a full-screen video may restart from the app's home page, the keyboard may open on the main screen, and some video apps show black on a second screen.
- **Xiaomi Camera** closes itself when the back screen isn't touched for a while, even while recording, so tap it now and then during a long video.
- **After a restart** Shizuku has to be started again (unless the phone is rooted). Mi Back Screen waits for it, then carries on.
- **Folder images stopped showing?** Choose the folder again (Wallpaper → Folder). Android can take back access to a folder, for example after it's moved or renamed.

## How it works

HyperOS doesn't let normal apps draw on the rear display, so Mi Back Screen uses Shizuku to run a fixed set of `am`, `input` and `cmd` commands (all in [`RearCommands.kt`](app/src/main/java/com/backscreen/wallpaper/core/RearCommands.kt)):

- **The wallpaper** is launched onto the rear display while unlocked. While locked, HyperOS only allows its own apps there, so it's opened on the main display and its task moved to the rear. Xiaomi's back screen app is restarted once so it doesn't take the screen back, and anything that closes the wallpaper is undone.
- **Notifications** come from a notification listener (granted with `cmd notification allow_listener`) and are shown inside the wallpaper window, so they appear at once.
- **Quick Switch** finds the app in front (`am stack list`) and moves its task to the back screen (`am display move-stack`), adjusting Xiaomi's timeout, density and rotation there and restoring each one afterwards.
- **The camera** opens with the same command Xiaomi's own back screen uses (`am start --display 1 …`), and closes with BACK.
- **The clock** keeps time on a dimmed back screen with an exact alarm each minute and a short draw wake lock, as the system's always-on displays do.

## Battery

Measured on a 17 Pro Max over an hour, locked, with the clock on the dimmed back screen: about **1.5 mAh** (0.02% of the battery). Panning costs about 20 mAh per hour the back screen is lit; a dimmed back screen shows its last frame and costs nothing extra. The charging animation runs for 3.5 seconds per plug-in.

## Privacy

Only the images or folder you pick are shared with the app, and chosen images are copied into its private storage (**Remove images** deletes them). Notifications are read only with Notification access and only while that tab is on. Their text is shown on the back screen, kept in memory only while it's in your shade, and never stored or sent. Quick Switch reads only the names of apps with a launcher icon. There's no camera permission: Xiaomi Camera takes and saves the photos. The app's data is left out of backups and transfers to a new phone.

In Dot matrix, **Local weather** uses Android’s approximate-location permission. It sends rounded coordinates to [Open-Meteo](https://open-meteo.com/en/docs) to update conditions about every 30 minutes while the clock is shown. When a new location can’t be read while the phone is locked, the clock uses the last location. You can turn it off from the same menu.

## Building

Requires JDK 21 (Robolectric needs it for the Android 16 tests) and the Android SDK.

```bash
./gradlew assembleDebug        # app/build/outputs/apk/debug/
./gradlew testDebugUnitTest    # unit tests
./gradlew assembleRelease      # app/build/outputs/apk/release/
```

A release build is signed using four settings, `MBS_STORE_FILE`, `MBS_STORE_PASSWORD`, `MBS_KEY_ALIAS` and `MBS_KEY_PASSWORD`, taken from environment variables or from `local.properties` (which isn't committed). Without them, `assembleRelease` makes an unsigned APK. Published releases are all signed with the same key, so each one installs over the last and keeps your settings. Every push runs the tests, lint and an unsigned release build on GitHub Actions.

## Licence

[MIT](LICENSE). Not affiliated with Xiaomi.
