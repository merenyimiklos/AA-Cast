# AA Cast

An Android Auto app that runs a chosen app (e.g. YouTube, Samsung Video Player, Chrome) on a **second, invisible screen** and shows it on the car display. Meanwhile the phone stays free to use, even locked or in a pocket.

> ⚠️ Watching video while driving is illegal and dangerous. Leave videos to the passengers or to a parked car.

The app is in English and switches to Hungarian on phones set to Hungarian.

Sibling project: **AA Mirror** (`../android auto file`) mirrors the phone screen. Compared with it, AA Cast:

| | AA Mirror | AA Cast |
|---|---|---|
| The phone stays usable | ❌ shows the same thing | ✅ |
| Any app in the car | ✅ | ✅ (chosen in the **Apps in the car** list) |
| One-time pairing (wireless debugging) | ❌ | ✅ |
| Screen capture permission on every start | ✅ needed | ❌ not needed |

## How does it work?

- The app registers with Android Auto as a **navigation app**, so it gets a full drawing surface that stays available while driving.
- Its own **server with developer (shell) privileges** (no root) creates a second, virtual screen and starts the chosen app there. The app draws that screen onto the car display.
- Touches in the car go straight to the second screen.
- **On a locked phone** the system would put the second screen to sleep too. So while the car is connected, the app keeps the system awake when the phone is switched off and only darkens the phone's display panel. The phone stays locked meanwhile.
- **On disconnect** the apps on the second screen (YouTube etc.) are parked on the phone instead of being stopped: on reconnect they continue where they left off (as long as the server is running).

## Setup (once)

1. **Install AA Cast** (building: see below).
2. Open the **AA Cast** app and allow:
   - notifications (for pairing, and to tell you when the app cannot start),
   - access to videos (for the Samsung Video Player video list and for videos sent from the phone).
3. **Pairing** (on a Wi-Fi network): in the AA Cast app tap **Pair**. Developer options open: *Wireless debugging* → turn on → *Pair device with pairing code*. Enter the six-digit code with the **Enter code** button of the **AA Cast pairing** notification (keep Settings open meanwhile).
4. Android Auto: *Settings → Android Auto → tap Version 10× → ⋮ → Developer settings →* turn on **Unknown sources**.
5. **Stock bottom bar (with apps):** install with KingInstaller (see Building). The “Stock Android Auto bar” line in the phone app shows whether it worked.

## Starting: automatic

AA Cast works with its own server with developer privileges, started through the phone's wireless debugging.

- **Starts on its own while the car is connected:** on connect, when Wi-Fi appears, and when the server stops. Without a car it does not touch wireless debugging, so it asks for no permission and leaves it off. A small foreground “standby” notification keeps the process alive. The app turns debugging off when the car disconnects and when Wi-Fi is lost (the server keeps running), so the system does not prompt on other networks. After a failed start it retries for about 4 minutes; after that a new Wi-Fi, a reconnect or the **Retry** button starts it again.
- **Bring to front on connect:** when on (the default), AA Cast opens on the car display by itself, no need to tap it in the launcher. It can be switched in the phone app.
- **Starting needs Wi-Fi.** With wireless Android Auto the phone is on the car adapter's Wi-Fi, which is fine too. The first time in the car the phone may ask whether to allow debugging on this network: choose **Always**.
- **Allowed Wi-Fi networks:** it starts on its own only on the Wi-Fi networks listed in the AA Cast app. The network of the first car start is added automatically; the list can be edited in the app (✕ remove, + add current). On a new network, **Retry** in the car starts it and adds the network. Android reveals the Wi-Fi name only with the location permission: the server grants it on start (location services must be on).
- **Once started**, the server runs until the phone restarts, even without Wi-Fi.
- If it cannot start, the car shows the reason and a **Retry** button, and the phone sends a notification.
- **When USB is connected** (e.g. wired Android Auto or a computer) the phone may restart debugging and with it the server. The app then restarts it by itself if Wi-Fi is available.

## Using it in the car

1. Open the **AA Cast** icon.
2. The first time the **“What should run in the car?”** picker appears. Later the last used app starts without the picker (or the video sent from the phone, if there is one).
3. The app picker (⌂) is a scrollable list; all checked apps are available in it, even while driving. The most recently used app comes first, followed by the order set on the phone.
4. Choose what appears in the app picker with **Apps in the car** in the AA Cast phone app: any installed app can be checked, and the checked ones can be reordered by dragging the ≡ handle. By default the video apps below and Maps are checked.

| Button (top right) | Function |
|---|---|
| ← | Back (only on the fallback / sideload surface; the template AA button bar has none because of its 4-button limit) |
| ⏪ | 10 seconds back |
| ⏯ | Play / pause |
| ⏩ | 10 seconds forward |
| ⌂ | App picker |

- If the app moved to the phone (see While using the phone), **Back to the car** and ⌂ replace the button bar.
- Android Auto hides the buttons after about 10 seconds; a tap brings them back.
- While the buttons are visible the picture is slightly smaller (with a narrow black band at the side) so they do not cover it. Once hidden it grows back immediately; the video does not stop or disappear meanwhile.
- **In split screen** the picture fits the left card.

### Maps next to the video

- In the app picker (⌂) the **Maps** item opens the phone's Google Maps next to the running video app, in the left third. The video keeps playing.
- If no video app is running yet, or Maps is already shown, it then asks what should go next to it (this is how the app on the right is swapped).
- Picking a video app (even the running one) gives the full screen again and Maps disappears. An app that is already running is not restarted.
- Maps is always full height; the buttons are only above the video. The ⏪ ⏯ ⏩ (and where present: ←) buttons act on the video.
- A touch goes where you tap. A drag goes to the window you tapped last; if you drag within 2 seconds after a tap, the drag starts exactly at the tap position.
- **Zoom in and out with a two-finger pinch** (e.g. in Maps), in the window between your two fingers.
- In the Android Auto split view (narrow card) only the video is shown.
- Two apps draw at once, so the phone gets warmer. When it warms up (42 °C) Maps turns off by itself and comes back after cooling down.
- **Seeking:** ⏪ ⏩ jump 10 seconds. The seek bar is dragged with “tap, then drag”: tap the seek bar thumb, lift your finger, and within 2 seconds drag sideways.

### Supported apps

Any installed app can be put in the car (**Apps in the car** in the phone app). The ones checked by default, and what to know about them:

- **YouTube**
- **Samsung Video Player:** the car shows the list of the phone's videos, and the Samsung player plays the chosen one.
- **My Files:** a video started from the Videos folder also plays in the car.
- **Gallery**
- **Chrome:** when searching, **the keyboard appears on the phone**, and the typed text goes into the Chrome shown in the car.
- **Netflix, Disney+, HBO Max, Prime Video:** DRM-protected services **show a black screen** (marked in the app picker too). This is copy protection and cannot be bypassed.
- **VLC:** for local videos.

### Sending a video from the phone

- On the phone, on a YouTube video (or any YouTube link, e.g. in a message or browser), tap **Share** and choose **Play in the car**. YouTube in the car starts playing that video.
- A video stored on the phone (Gallery, My Files) can be sent the same way: the Samsung Video Player plays it in the car. Only videos in the phone's media store can be sent, and access to videos must be allowed in AA Cast.
- If AA Cast is not running in the car at the moment (e.g. you send it at home), the video starts the next time AA Cast opens in the car. A sent video expires after 12 hours.

### While using the phone

- You can use, lock or pocket the phone freely while the picture keeps going in the car.
- On a locked phone the phone display stays dark. The first press of the **power button** shows the lock screen; the next time it is switched off it goes dark again.
- If you also open an app (e.g. YouTube) on the phone, it may move to the phone and disappear from the car. The car then shows a message and a **Back to the car** button that continues where it left off (picking the same app in the app picker also brings it back). Locking the phone sends the app back to the car by itself.

### Automatic protection

| Event | Action |
|---|---|
| Battery above 42 °C | Warning; if Maps was next to the video, it **turns off** (less heat). Comes back after cooling down |
| Battery above 47 °C | Playback stops; after cooling down it **resumes by itself**, or use the **Restart** button |
| The app crashes or the system stops it on the car display | Restarts by itself (at most twice within 2 minutes) |
| The app moves to the phone | Message and **Back to the car** button; locking the phone sends it back by itself |
| Disconnecting from the car | Running apps are **parked** on the phone (the state of YouTube etc. is kept) and the second screen stops. They come back on reconnect |

## Known limitations

- **Two car variants, one goal: the stock AA bottom bar.** The template `CarAppService` provides the full stock bar (app launcher + dock). Android Auto allows it (TEMPLATE) in the launcher only if the installer is the Play Store *and* the installation was initiated by the system package installer (e.g. KingInstaller). Then the app disables the parked `CarActivity` so the launcher offers the template path. With a sideload / plain `adb install` the `CarActivity` stays (simplified bar). The phone app shows which path is active. On connect the template variant may also start by itself if it was the last navigation app.

- **Long press** does not work, because Android Auto does not send such an event.
- **For drags** Android Auto does not tell where the touch started, so the app starts it from the center of the picture, or from the tap position if you tapped within 2 seconds before. That is why the seek bar is dragged with “tap, then drag”.
- **For pinches** Android Auto only gives the zoom factor, not the finger positions. So the app puts two fingers down around the focus point and detects the end of the pinch from a short pause. If the fingers reach the edge of the picture it starts over within the same gesture, so zooming does not get stuck.
- **Double tap** is forwarded by Android Auto too slowly (700 ms+); YouTube takes it as two separate taps.
- Android Auto does not report **hiding the buttons**; the app tracks it with its own 10-second timer.
- **Scrolling and sound** could not be tested on the simulator.
- **Starting the server needs Wi-Fi** (the car adapter's is fine). Without Wi-Fi only an already running server works.
- Android Auto does not allow hiding **its own bottom bar** and button bar, and the position and size of the buttons cannot be changed.

## Troubleshooting

The **Log** button in the phone app shows the events (car connection, second screen, server, temperature, errors). Share it with the **Copy** button.

| Problem | Solution |
|---|---|
| No icon / no stock bottom bar | Install with KingInstaller (Installed by: Play Store). A plain `adb install -i com.android.vending` is often not enough on newer AA. Android Auto → Unknown sources. Check the “Stock Android Auto bar” line in the phone app. |
| “Pair AA Cast once…” in the car | AA Cast app → **Pair** (see Setup) |
| “Could not start…” in the car | Connect the phone to Wi-Fi (the car adapter's is fine), then **Retry** |
| Black or frozen picture | A DRM app (Netflix etc.). With a broken car surface the app requests a new one by itself; if the picture still does not come through, it shows a message: switch to another app in the car, then back |
| An app does not start | The “Launch failed” line in the log shows the reason |
| The app disappeared from the car | If it moved to the phone: **Back to the car** button, or lock the phone. If it crashed, it restarts by itself; after crashing twice, restart it from the app picker. The “moved to the phone”, “stopped” and “App watch error” lines in the log show what happened |
| When sharing: “Only a YouTube link or a video stored on the phone…” | Other links cannot be sent. For a video file, allow access to videos in AA Cast; only videos in the phone's media store can be sent |
| The sent video does not start in the car | The errors after the “Starting video sent from the phone” line in the log show the reason |

## Building and installing

```sh
./gradlew assembleDebug
```

**For the stock AA bottom bar** (recommended): install the APK with [KingInstaller](https://github.com/fcaronte/KingInstaller) (Installed by: Play Store; Shizuku Trick if needed). Install every update this way, otherwise it falls back to the simplified bar.

For development / fallback:

```sh
adb install -r -i com.android.vending app/build/outputs/apk/debug/app-debug.apk
```

On newer Android Auto `-i` alone is often not enough for the template launcher (the initiator is the shell, not the package installer).

## Project structure

```
app/src/main/
├── res/values/strings.xml       User-facing texts (English)
├── res/values-hu/strings.xml    Hungarian translation
└── java/hu/tukor/aacast/
    ├── App.kt, Prefs.kt, EventLog.kt, Listeners.kt   Startup, settings, log, listeners
    ├── PhoneViews.kt            Shared look of the phone screens
    ├── MainActivity.kt          Phone screen: pairing, permissions, Wi-Fi list
    ├── CarAppsActivity.kt       “Apps in the car”: what appears in the car app picker, and in which order
    ├── ShareActivity.kt         “Play in the car” in the share menu
    ├── LogActivity.kt           Log and Android Auto diagnostics
    ├── PairingReceiver.kt       Entering the pairing code from a notification
    ├── KeepAliveService.kt      “Standby” notification: keeps the process alive for car starts
    ├── BootReceiver.kt          Starting after a phone restart
    ├── ShellBinderProvider.kt   Hands the server to the app (only the shell may call it)
    │
    ├── shell/                   The server with developer privileges (app_process), runs in a separate process
    │   ├── ShellServer.kt           Entry point: hands the service to the app
    │   ├── ShellService.kt          Dispatching calls (Binder)
    │   ├── ShellProtocol.kt         Call codes, display slots (video, Maps), root tasks
    │   ├── VirtualDisplays.kt       The second displays
    │   ├── ActivityStarter.kt       Starting apps on the second display
    │   ├── TaskMover.kt             Querying and moving tasks, parking on disconnect
    │   ├── InputInjector.kt         Touch, two fingers, key presses
    │   ├── PhonePower.kt            Phone panel on/off, keeping awake, sleep reason
    │   ├── SystemDiagnostics.kt     Android Auto log and installation details
    │   └── SystemAccess.kt          Running commands, system services
    │
    ├── connection/              The app's connection to the server
    │   ├── ShellGate.kt             Server state and automatic start
    │   ├── ShellClient.kt           Calling the server
    │   ├── AdbStarter.kt            Built-in ADB client: pairing, starting the server
    │   └── WifiNetworks.kt          Allowed Wi-Fi networks
    │
    ├── background/              Background work while the car is connected
    │   ├── CarConnectionWatcher.kt  Handling connect / disconnect
    │   ├── PhoneScreenKeeper.kt     Locked phone: system awake, panel dark
    │   ├── ThermalGuard.kt          Temperature watch
    │   ├── CarEvents.kt             Events for the car screen
    │   ├── CarForeground.kt         Bringing AA Cast to the front on connect
    │   ├── CarEntryMode.kt          Template launcher or CarActivity fallback
    │   ├── AaDiagnostics.kt         Saving Android Auto diagnostics
    │   └── Notifications.kt         Notification channels
    │
    ├── media/
    │   ├── VideoStore.kt            Videos stored on the phone
    │   └── SharedVideo.kt           The pending video sent from the phone
    │
    └── car/                     The car display
        ├── SecondScreenCarAppService.kt  Template entry (stock AA bar)
        ├── SecondScreen.kt               Car screen (template)
        ├── CarActivity.kt                Fallback activity (simplified bar)
        ├── CarController.kt              Logic shared by the two surfaces: buttons, app picking, heat
        ├── CarApps.kt                    Known apps, app picker order
        ├── AppPicker.kt                  “What should run in the car?” list (on both surfaces)
        ├── SurfacePicker.kt              The app picker on the template surface's picture
        ├── VideoListScreen.kt            Video list for the Samsung player
        ├── display/
        │   ├── DisplayLink.kt            Car surface ↔ second displays: creating, launching apps, sent videos
        │   ├── Pane.kt, PaneLayout.kt    The two windows (video, Maps) and their layout
        │   ├── AppWatchdog.kt            App watch: app moved to the phone or stopped
        │   ├── OutputRecovery.kt         Recovering an invalid car surface
        │   ├── SurfaceOverlay.kt         Our own view (e.g. the app picker) above the second displays
        │   └── SecondRenderer.kt         Drawing the second displays and our own view to the car (OpenGL)
        ├── input/
        │   ├── TemplateGestures.kt       Template surface: tap, drag, pinch
        │   └── ActivityTouches.kt        Fallback activity: real (two-finger) touches
        └── views/
            ├── CarViews.kt               Shared view elements
            └── ListOverlay.kt            Scrollable list (app picker, videos)
```
