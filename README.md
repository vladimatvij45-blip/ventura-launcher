# Ventura Launcher — stage 6

Android 11+ landscape launcher project, continuing the supplied stage-one skeleton.

## Implemented in stages 2–6

- Ventura-style desktop wallpaper cropped from the supplied visual reference.
- In-launcher menu bar with Finder/File/Edit/View/Go/Window/Help menus, status glyphs, and a live clock.
- Horizontal Dock containing installed launcher apps; tap an icon to open the app.
- macOS 27 icon-pack artwork for recognized apps. Other apps use their installed Android icon clipped to a squircle.
- Three persistent visual themes: Ventura, Midnight, and Aqua.
- Android Settings and default-home selection shortcuts in the Apple menu.
- Launchpad-style app grid opened from the Dock, with text search, horizontal swipe pages, page indicators, and tap-to-launch behavior.
- Spotlight-style app search from the menu bar, Apple menu, or Spotlight glyph; results search installed app names only.
- Control Center-style panel showing Wi-Fi, Bluetooth, and battery status. Its tiles open Android settings panels; they do not directly toggle restricted system settings.
- Window menu with a chooser to launch an installed app using suggested freeform bounds through Android's public `ActivityOptions.setLaunchBounds` API.
- A clear in-app explanation of Android 11's freeform and traffic-light limitations.
- Mission Control-inspired overlay listing up to 12 apps most recently launched from this launcher, with relaunch and clear-history actions.

## Platform boundaries

The menu bar, Dock, Spotlight panel, and Control Center panel are drawn by this app and appear only while this launcher is active. Spotlight searches installed app names only. Control Center tiles open Android settings panels rather than changing restricted system toggles directly. These surfaces do not replace Android navigation, quick settings, or notification shade.

The freeform action supplies suggested bounds only. Android 11, the device manufacturer, and the target app decide whether those bounds can be honored; the OS may open the app normally/full-screen instead. The launcher does not force hidden windowing modes, modify another app's `resizeableActivity`, or use root/system-overlay permissions. Therefore, macOS-style red/yellow/green controls cannot be drawn over or used to control arbitrary apps. This stage illustrates those controls in the limits dialog and delegates actual app window management to Android.

Mission Control shows only the launch history recorded locally by this launcher, not live task thumbnails or a list of every currently running app. Android controls the Recents/task-switcher surface and does not allow an ordinary launcher to enumerate or manipulate all app tasks without privileged access. The local list stores component identifiers only and can be cleared from Mission Control; no usage-access permission is requested.

`QUERY_ALL_PACKAGES` is used to list installed launchable apps on Android 11. Distribution through Google Play may require policy review; this project is intended for local installation/testing.

## Build

Open this folder in Android Studio with an Android SDK installed, or run:

```bash
gradle assembleDebug
```

The debug APK is written to `app/build/outputs/apk/debug/`. The current workspace did not include Gradle or an Android SDK, so no APK was built here; the project source and generated resources are included.

## Icon pack note

See `app/src/main/assets/ICON-PACK-ATTRIBUTION.md` for the attribution/disclaimer copied from the provided icon-pack repository.

## Stage 6.1 fixes

- `tools/render_icon_pack.py` now rasterizes SVG layers itself (no rsvg/magick needed), applies layer scale/translation, `multiply`/`plus-lighter` blending, and paints fill-less black glyph layers white. Books, Notes, Safari, Calendar, Passwords, Photo Booth now render correctly. Maps, Contacts, TextEdit, Find My, Font Book, Shortcuts and Stocks are still approximations (Liquid Glass effects are not reproduced).
- Dock: Finder first, then Launchpad; macOS icons are no longer clipped or outlined.
- Launchpad: blurred wallpaper background (blur needs Android 12+; on Android 11 it shows the unblurred wallpaper), 6 columns on wide screens, 64dp icons.
- App-name matching uses word-prefix boundaries instead of substrings.
- Not built or run: no Android SDK was available.

## Several app windows

Android 11 only shows apps in windows if freeform is enabled on the device: Developer options -> "Enable freeform windows" and "Force activities to be resizable", then reboot. The launcher passes suggested bounds; without those options each app opens full-screen.

This code has not been compiled or run locally.
