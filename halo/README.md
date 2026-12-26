# Halo

A camera-hole island and a "save this screen" memory for Galaxy phones, modelled on how Fluid
Cloud and Mind Space behave on OxygenOS. It is written from scratch and contains no OnePlus code.

It is tested on an Android 14 emulator, whose looks and camera cutout differ from a Galaxy phone's.

## Install

Get `Halo.apk` from the newest **Build APK** run on the repository's **Actions** tab (under
Artifacts), open it in My Files and allow installing from that source. If Auto Blocker stops it,
turn it off under Settings > Security and privacy for the install.

Without the `DEBUG_KEYSTORE_BASE64` secret described in the [main README](../README.md), an
update needs an uninstall first, **which deletes everything Halo has saved**.

Open Halo and turn on:

- **Accessibility service**, which draws the island and takes screenshots.
- **Notification access**, which tells the island what is running.

Halo says "working" beside each one once Android has really started it.

If a switch is greyed out or Android answers "Restricted setting", that is its block on apps
installed from a file:

1. Tap the switch once, so Android shows its refusal, and tap OK. The option in step 3 only
   appears after this.
2. Go back to Halo and tap **App info**.
3. Tap the three dots at the top right, then **Allow restricted settings**.
4. Go back and turn the switch on.

If there are no three dots, turn off Auto Blocker and start again at step 1.

## The island

It appears around the camera for timers and stopwatches, calls, navigation, downloads, Android
Live Updates and music, and slides away when nothing is running. **Try a demo** in the app shows
it without starting anything.

| Gesture | Capsule | Expanded card |
| --- | --- | --- |
| Tap | Expand | Open the app |
| Press and hold | Expand | Notification settings for that app |
| Swipe down | Expand | |
| Swipe left or right | Switch between two activities | Close |
| Swipe up | Hide this activity | Close |

Tapping anywhere outside the card closes it.

Halo finds the camera from the cutout Android reports, and looks again whenever the screen
changes, so on a foldable it moves to the other screen's camera when you fold or unfold. A screen
that reports no camera at the top gets the island in the middle.

If the capsule does not sit right, use **Adjust fit** in the app to change its height, width and
position. The folded and unfolded screens keep separate settings.

It stays off the lock screen, where Samsung's Now Bar already does this job, and hides
when a phone is on its side, but not on an unfolded screen. One UI shows some of the same activities in its own status bar chips, so you may see
both.

## Saving the screen

Save what is on screen with any of these:

- the **Save screen** quick settings tile,
- the square button on an expanded island,
- the Side button: Settings > Advanced features > Side button > Double press > Open app, then
  **Save screen**,
- **Share** > **Save to Halo** from another app, for a picture or text.

Halo reads the text, files the item under Events, Shopping, Travel, Food, Links or Notes, and
offers to add dates to the calendar, open links, call numbers or map addresses. Search covers
the captured text and your notes.

## How it differs from OxygenOS

- No three-finger swipe. One UI does not give apps that gesture.
- No AI summaries and no asking questions about what you saved. Titles, summaries and
  categories come from fixed rules, so they will sometimes be wrong. Search matches words.
- No press-and-hold voice memo. Your keyboard's voice typing works in the note field.
- Text is read in the Latin alphabet only.
- Apps that draw their own notification layouts may not say enough to appear on the island, or
  may appear without a running time.
- Apps that block screenshots, such as most banking apps, come out blank or fail.

## Privacy

Screenshots and their text stay in the app's private storage and are processed on the phone.
Halo sends them nowhere unless you use Share or open something from a saved item.
Notifications are read to draw the island and are not stored.

The app can use the network because of ML Kit, which reads the text and dates. Its
[terms](https://developers.google.com/ml-kit/terms) say pictures, text and results are not sent
to Google, but the library does download models and send Google
[device, app and performance data](https://developers.google.com/ml-kit/android-data-disclosure).
