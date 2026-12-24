# Depth Clock

Clock widgets for Galaxy phones with the iOS depth effect: the subject of your photo, or the
skyline, sits in front of the time.

## Install

Get `DepthClock.apk` from [the latest build](#automatic-builds), open it in My Files and allow
installing from that source.
If Auto Blocker stops it, turn it off under Settings > Security and privacy for the install.

## Use

1. Open Depth Clock and tap **Choose photo**. Photos with a clear person, pet or object work,
   and so do towers, bridges, buildings or mountains against the sky. The first run may wait
   while Google Play services downloads the subject model.
   The app then frames the photo and places the clock where its highest point passes in front
   of the digits. **Auto arrange** does that again after you change things.
2. Pick font, thickness, size, stretch, layout and colour. Drag the preview to place the
   clock or reframe the photo.
3. Tap **Add to home screen**. To edit later, long press the widget and open its settings.

**Blend with home wallpaper** makes the widget see-through, so the depth effect looks like
part of your wallpaper. Android does not tell an app where its widget is or how the wallpaper
is cropped, so the app reads both from a screenshot:

1. Turn the switch on and save the widget. It shows a pink frame.
2. Move or resize it so the top of your subject is inside the frame.
3. Take a screenshot of that home screen and do not crop it.
4. Open Depth Clock again and choose the screenshot, then save.

Repeat this if you move or resize the widget, change wallpaper, or switch dark mode and your
phone dims the wallpaper. Turn wallpaper motion effects off.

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

The tests draw the widgets and the editor into `app/build/screenshots`.
`tools/make_layouts.py` generates the widget layouts, `tools/make_fonts.py` the fonts.
Fonts are under the SIL Open Font License, see `licenses/`.
