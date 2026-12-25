# Depth Clock

Clock widgets for Galaxy phones with the iOS depth effect: the subject of your photo, or the
skyline, sits in front of the time.

This repository also holds [Halo](halo/README.md), a separate app with a camera-hole island and
screen saving.

## Install

Get `DepthClock.apk` from [the latest build](#automatic-builds), open it in My Files and allow
installing from that source.
If Auto Blocker stops it, turn it off under Settings > Security and privacy for the install.

## Use

There are two kinds of widget.

**Blend in** (the default) makes the widget see-through, so the clock looks like part of your
wallpaper. Android does not tell an app where its widget is or how the wallpaper is cropped,
so the app reads both from a screenshot:

1. Open Depth Clock and tap **Add to home screen**. The widget shows a pink frame.
2. Move or resize the frame so the top of your subject is inside it.
3. Take a screenshot of that home screen and do not crop it.
4. Open Depth Clock again and tap **Choose screenshot**. The widget updates at once.

To redo it after moving the widget or changing wallpaper, open the app and tap **Show the
frame again**. Turn wallpaper motion effects off. Dark mode wallpaper dimming also changes
what the screenshot has to match.

**Photo card** draws its own photo inside the widget, so it does not need to match the
wallpaper. Tap **Choose photo**, then **Add to home screen**.

Subjects can be people, pets and objects, or towers, bridges, buildings and mountains against
the sky. The app places the clock where the highest point passes in front of the digits, and
**Auto arrange** does that again. Font, thickness, size, stretch, layout and colour are all
adjustable.

The fonts are the ones built into the phone. A home screen will not load a font file bundled
with an app, so a bundled font would only ever show in the editor. Some built-in fonts come in
few weights, so the thickness slider changes them less.

Samsung's own clock fonts are offered too, on phones that have them. They come in one weight
each, and the date beside them is set in One UI Sans.

**Lock screen:** add **Lock screen clock** from the lock screen's widget picker.

## Automatic builds

Every push runs the tests and builds the APK. To download it, sign in to GitHub, open the
**Actions** tab, pick the newest **Build APK** run and take **DepthClock** under Artifacts. It
arrives as a zip with the APK inside.

For a new APK to install over the old one, every build must use the same signing key. Save a
debug keystore, base64 encoded, as the repository secret `DEBUG_KEYSTORE_BASE64` (Settings >
Secrets and variables > Actions). Without it each build gets a new key, and you have to
uninstall the app first, which removes your designs. Never commit the keystore.

## What One UI does not allow

- Lock screen widgets are one row, one colour. There is no full photo depth clock there. One UI
  tints the lock widget with your lock screen clock colour.
- Apps cannot read Samsung's lock screen clock settings or the wallpaper image. The editor
  offers similar options, and can take its colour from the lock screen wallpaper.
- The lock screen widget uses Samsung declarations that are not a published API, so an update
  can break it.

## How it works

A widget stacks: photo, `TextClock`, cut-out subject, date. `TextClock` ticks by itself, so the
app sets no alarms and runs no service. The cut-out combines ML Kit's subject model with a
skyline detector (`Skyline.kt`) that separates whatever stands against the sky. Both run on the
phone. The skyline detector needs a fairly smooth sky along the top of the picture.

## Build

Needs JDK 17 or newer and Android SDK platform 37.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The tests draw the widgets and the editor into `app/build/screenshots`, and Halo's screens into
`halo/build/screenshots`.
`tools/make_layouts.py` generates the widget layouts.
