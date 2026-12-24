# Depth Clock

Clock widgets for Galaxy phones with the iOS depth effect: the subject of your photo sits in
front of the time.

## Install

Build the APK (see [Build](#build)), copy `app/build/outputs/apk/debug/app-debug.apk` to the
phone, open it in My Files and allow installing from that source.
If Auto Blocker stops it, turn it off under Settings > Security and privacy for the install.

## Use

1. Open Depth Clock and tap **Choose photo**. Photos with a clear person, pet or object work
   best. The first run may wait while Google Play services downloads the subject model.
2. Pick font, thickness, size, stretch, layout and colour. Drag the preview to place the
   clock or reframe the photo.
3. Tap **Add to home screen**. To edit later, long press the widget and open its settings.

**Blend with home wallpaper** makes the widget see-through, so the depth effect seems to be
part of your wallpaper. Set the same photo as home wallpaper (the app has a button), then drag
with **Photo** selected until the edges line up. This is aligned by hand: an app cannot ask
where its widget is on screen.

**Lock screen:** add **Lock screen clock** from the lock screen's widget picker.

## What One UI does not allow

- Lock screen widgets are one row, one colour. There is no full photo depth clock there. One UI
  tints the lock widget with your lock screen clock colour.
- Apps cannot read Samsung's lock screen clock settings or the wallpaper image. The editor
  offers similar options, and can take its colour from the lock screen wallpaper.
- The lock screen widget uses Samsung declarations that are not a published API, so an update
  can break it.

## How it works

A widget stacks: photo, `TextClock`, cut-out subject, date. `TextClock` ticks by itself, so the
app sets no alarms and runs no service. The subject is found on the phone with ML Kit.

## Build

Needs JDK 17 or newer and Android SDK platform 37.

```bash
./gradlew testDebugUnitTest assembleDebug
```

The tests draw the widgets and the editor into `app/build/screenshots`.
`tools/make_layouts.py` generates the widget layouts, `tools/make_fonts.py` the fonts.
Fonts are under the SIL Open Font License, see `licenses/`.
