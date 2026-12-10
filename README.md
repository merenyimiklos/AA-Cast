# AA Cast

Watch any phone app — YouTube, your own videos, Chrome, Maps — on your car's Android Auto screen, while the phone itself stays free to use (even locked, in your pocket).

> ⚠️ Watching video while driving is illegal and dangerous. Leave videos to the passengers or to a parked car.

## What you need

- An Android phone with Android Auto (tested on a Samsung Galaxy S24+, Android 17)
- Wi-Fi for the first start in the car (wireless Android Auto's own Wi-Fi is fine)
- No root

## Install with KingInstaller

AA Cast has to be installed with [KingInstaller](https://github.com/fcaronte/KingInstaller), so that Android Auto treats it as a Play Store app:

1. Open the AA Cast APK with KingInstaller.
2. Set **Installed by: Play Store** (use the *Shizuku trick* if KingInstaller asks for it) and install.
3. Install **every update** the same way.

Why: Android Auto gives its full bottom bar, and keeps the app in its launcher while driving, only to apps installed from the Play Store. Installed any other way (tapping the APK, `adb install`), AA Cast falls back to a simplified bar, and Android Auto may hide it while driving. The **Stock Android Auto bar** line in the phone app shows whether the install is right.

## Setup (once)

1. Open **AA Cast** on the phone and allow notifications and access to videos.
2. On Wi-Fi, tap **Pair**. In *Wireless debugging* choose *Pair device with pairing code*, then type the code into the AA Cast notification.
3. In Android Auto: *Settings → tap Version 10× → ⋮ → Developer settings →* turn on **Unknown sources**.

From then on AA Cast starts by itself when you connect to the car. The first time, the phone may ask about debugging on the car's Wi-Fi: choose **Always**.

## In the car

Open **AA Cast**. The ⌂ button shows your apps; the last used one is always first.

| Button | |
|---|---|
| ⏪ ⏩ | 10 seconds back / forward |
| ⏯ | Play / pause |
| ⌂ | Pick an app, or put **Maps** next to the video |

- **Tap** works anywhere. **Pinch** with two fingers to zoom (e.g. in Maps).
- **Seek bar:** tap its thumb, lift your finger, then drag sideways within 2 seconds.
- If an app jumps over to the phone, tap **Back to the car** (or just lock the phone).

Choose which apps appear, and in what order, under **Apps in the car** in the phone app.

## Send a video from the phone

Tap **Share → Play in the car** on a YouTube video or link, or on a video in Gallery / My Files. It starts in the car — or the next time you open AA Cast there.

## Good to know

- Netflix, Disney+, HBO Max, Prime Video and banking apps show a **black screen** in the car (copy protection).
- If the phone gets too hot, Maps turns off first, then playback pauses; it resumes after cooling down.
- Double tap and long press do not work in the car (Android Auto does not pass them on).

## Problems?

| Problem | Try |
|---|---|
| No AA Cast icon in the car | Reinstall with KingInstaller; check *Unknown sources* in Android Auto |
| “Pair AA Cast once…” in the car | Phone app → **Pair** |
| “Could not start…” in the car | Connect the phone to Wi-Fi, then **Retry** |
| Something else | Phone app → **Log** → **Copy**, and send it along with your report |

Developer documentation: [DEVELOPMENT.md](DEVELOPMENT.md)
