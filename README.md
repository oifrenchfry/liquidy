# Liquidy (oifrenchfry's fork)

An Android launcher with a glass look: home screen, Control Center, Notification Center, lock screen and more.

This is a fork of [**janhurn9400/liquidy**](https://github.com/janhurn9400/liquidy). Liquidy was created by
[janhurn9400](https://github.com/janhurn9400), and the original project's
[README](https://github.com/janhurn9400/liquidy#readme) describes the base app. This fork adds features on top of it,
built with AI help (Claude). License: [GPL-3.0](LICENSE), the same as the original.

<p>
  <img src="docs/media/framed/pages.webp" alt="Swiping between the Today view, Home Screen and App Library" width="49%">
  <img src="docs/media/framed/folder.webp" alt="A folder opening out of its icon" width="49%">
</p>

<sub>The pictures are the original project's demo recordings.</sub>

## What this fork adds

- Control Center and Notification Center over other apps, a Dynamic Island and notification banners
- A lock screen that can show when the phone wakes, with its own editor, widgets and Focus modes
- Video and live wallpapers, and more icon styles
- More widgets, including extra large ones, and more Home Screen and App Library editing
- Search with an optional assistant whose model you download and run on the phone
- Optional extras, off by default: Tweaks (*Settings › Tweaks*) and an app switcher

## Install 0.16.0

Needs **Android 13 or newer** on a 64-bit ARM phone (arm64).

1. Download `liquidy-0.16.0.apk` from [the latest release](https://github.com/oifrenchfry/liquidy/releases/latest).
2. Install it, open it and set it as your home app.

**It does not install over the official Liquidy**, because it is signed with a different key. You have to uninstall
the official app first, and **that erases your home screen layout**.

Plugins are already built into this APK. Don't use the original project's plugin downloads with it: their code does
not match.

## What needs Shizuku, Magisk or a computer

The launcher works without root. Some things need more:

| Feature | What it needs |
|---|---|
| Notification banners instead of Android's pop-ups | The one-time unlock (*Settings › Permissions*, one `adb` command from a computer), Shizuku or root |
| App switcher with pictures of your apps | [Shizuku](https://shizuku.rikka.app). Without it, Android's own switcher opens |
| Some Control Center switches | Shizuku or root |
| App open and close animations | Magisk, with `liquidy-magisk.zip` from **this fork's** release (the original one lacks a permission this version needs) |

Dynamic Island needs notification access. Controls over other apps need the accessibility service. Android asks you
for each permission.

## Untested and limited

Parts were tried on a Pixel 9 Pro. Other phones, foldables and tablets have not been tried with this fork's changes.

**Not yet tried on a phone:** the app switcher, the assistant answering with a real model, and the newest gesture,
widget and large text changes.

**Known limits**

- Over video and live wallpapers the glass is flat: it does not bend the wallpaper.
- Control Center is hard to read over white apps.
- On the locked screen, a swipe from the very top opens Android's own shade.
- Much of the look and motion is estimated by eye and not measured against the original.

## Privacy

The network is used for weather (Open-Meteo), update checks (GitHub) and, when you use them, the news and stocks
widgets (Global Voices or your own feed, Yahoo Finance), web search and its suggestions, and the assistant's lookups
and model download (huggingface.co). The app switcher's pictures stay in memory and are never saved or sent.

## Build

```bash
./gradlew :app:assembleRelease -PbundleRelease
```

The released code is on the [`release-0.16.0`](https://github.com/oifrenchfry/liquidy/tree/release-0.16.0) branch.
Development happens on [`ios27-finishing`](https://github.com/oifrenchfry/liquidy/tree/ios27-finishing).

Not affiliated with or endorsed by the maker of the design it takes after. No assets from that maker are included.
