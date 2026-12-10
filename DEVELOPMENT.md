# AA Cast — developer notes

## How it works

- The app registers with Android Auto as a **navigation app** (template `CarAppService` + `NavigationTemplate`), which gives it a full drawing surface that stays available while driving.
- A **server with shell privileges** (`app_process`, started over the phone's own wireless debugging; no root) creates virtual displays and starts the chosen apps on them. The app composites those displays onto the car surface with OpenGL (`SecondRenderer`).
- Two display slots: **video** (right / full) and **Maps** (left third). Touches from the car are mapped to the slot under the finger and injected by the server.
- The app picker on the template surface is our own `View` tree, rendered through a `Presentation` on a private virtual display and composited above the slots (`SurfaceOverlay`). This avoids Android Auto's 6-item limit for template lists while driving.
- **Locked phone:** the system would also put the virtual displays to sleep, so while the car is connected the server keeps the system awake (`userActivity`) and only the phone panel is turned off (`PhoneScreenKeeper`).
- **Disconnect:** apps on the virtual displays are parked on the phone instead of being killed and brought back on reconnect (`TaskMover`).
- The server exits when the APK it was started from disappears (every app update), so the Binder protocol can change freely between versions.

## Server start

- Started automatically only while a car is connected: on connect, when Wi-Fi appears, and when the server stops. Retries for about 4 minutes, then waits for a new trigger (Wi-Fi, reconnect, **Retry**).
- Uses wireless debugging only on the Wi-Fi networks allowed in the app (the first car network is added automatically) and turns it off again on disconnect / Wi-Fi loss, so the system does not prompt elsewhere. Reading the SSID needs the location permission, which the server grants itself.
- One-time pairing uses the built-in ADB client (`AdbStarter`, libadb-android). The pairing code is entered from a notification, because it is only valid while the Settings screen stays open.
- Once running, the server survives Wi-Fi loss until the phone restarts. A USB connection may restart adbd and with it the server; the app restarts it.

## Building and installing

```sh
JAVA_HOME=/path/to/jdk17 ./gradlew assembleDebug
```

Install with [KingInstaller](https://github.com/fcaronte/KingInstaller) (*Installed by: Play Store*). Android Auto allows the template path (stock launcher + dock) only if the installer is the Play Store **and** the install was initiated by the system package installer. In that case the app disables the parked `CarActivity` (`CarEntryMode`).

**Do not use `adb install`**, not even with `-i com.android.vending`: the initiator becomes `com.android.shell`, Android Auto rejects the template service (“Package DENIED; failed all other checks”) and the car falls back to the simplified `CarActivity`. The desktop head unit allows the template path regardless of the installer, so DHU tests do not reveal this.

Check the install with:

```sh
adb shell dumpsys package hu.tukor.aacast | grep -E "installerPackageName|initiatingPackageName"
```

## Platform limitations (template surface)

`SurfaceCallback` only delivers finished gestures, no raw touches:

- **Drag:** no start position. The drag starts at the center of the focused slot, or at the last tap if it was within 2 seconds (“tap, then drag” — needed for seek bars).
- **Pinch:** only a relative scale factor. Two fingers are placed around the focus point; the end of the gesture is detected by a 300 ms pause; at the span limits the fingers are lifted and put down again.
- **Double tap** arrives too slowly (700 ms+) and becomes two taps. **Long press** is not delivered.
- **Button bar hiding** is not reported; an own 10-second timer tracks it (`SecondScreen`).
- The action strip allows at most 4 actions; Android Auto's own bottom bar cannot be hidden.
- After an update or at startup Android Auto often hands over an invalid surface; `OutputRecovery` requests a new one a few times.

The fallback `CarActivity` receives real touches (`ActivityTouches`), so these limits do not apply there.

## Automatic protection

| Event | Action |
|---|---|
| Battery above 42 °C | Warning; Maps next to the video turns off; comes back after cooling |
| Battery above 47 °C | Playback stops; resumes after cooling, or **Restart** |
| App crashes on a virtual display | Relaunched (at most twice within 2 minutes) |
| App moves to the phone | Message and **Back to the car**; locking the phone brings it back |
| Car disconnects | Apps are parked on the phone, displays released |

## Debugging

The in-app **Log** (`EventLog`, `files/events.log`) records car connection, displays, server, temperature and errors. **Android Auto diagnostics** saves the Android Auto validator lines and install details (`AaDiagnostics`).

```sh
adb shell run-as hu.tukor.aacast cat files/events.log | tail -100
```

Useful log lines: “Launch failed”, “moved to the phone”, “stopped”, “App watch error”, “Starting video sent from the phone”, “Drag from the tap position”, “Pinch”. The server's own output goes to `/data/local/tmp/aacast_server.log`.

## Conventions

- Code, log lines, comments and documentation are in **English**.
- Every user-facing text lives in `res/values/strings.xml` (English) **and** `res/values-hu/strings.xml` (Hungarian). The shell server has no resources and stays English-only.
- Hungarian texts avoid an article before app names (“Átkerült a telefonra: %1$s”), because *a/az* depends on the name.
- Comments only where something is non-obvious (platform workarounds).
- Do not rename manifest components, `SharedPreferences` keys or the `adb.key` / `adb.crt` files: the launcher shortcut, Android Auto entry, settings and pairing depend on them.

## Project structure

```
app/src/main/
├── res/values/strings.xml       User-facing texts (English)
├── res/values-hu/strings.xml    Hungarian translation
└── java/hu/tukor/aacast/
    ├── App.kt, Prefs.kt, EventLog.kt, Listeners.kt   Startup, settings, log, listeners
    ├── PhoneViews.kt            Shared look of the phone screens
    ├── MainActivity.kt          Phone screen: pairing, permissions, Wi-Fi list
    ├── CarAppsActivity.kt       “Apps in the car”: selection and order (drag & drop)
    ├── ShareActivity.kt         “Play in the car” in the share menu
    ├── LogActivity.kt           Log and Android Auto diagnostics
    ├── PairingReceiver.kt       Entering the pairing code from a notification
    ├── KeepAliveService.kt      Foreground “standby” service
    ├── BootReceiver.kt          Start after a phone restart
    ├── ShellBinderProvider.kt   Hands the server's Binder to the app (shell only)
    │
    ├── shell/                   Server (app_process), separate process
    │   ├── ShellServer.kt           Entry point
    │   ├── ShellService.kt          Binder call dispatch
    │   ├── ShellProtocol.kt         Call codes, display slots, root tasks
    │   ├── VirtualDisplays.kt       Virtual displays
    │   ├── ActivityStarter.kt       Starting apps on a display
    │   ├── TaskMover.kt             Task queries, moving, parking
    │   ├── InputInjector.kt         Touch, two fingers, keys
    │   ├── PhonePower.kt            Phone panel, keep awake, sleep reason
    │   ├── SystemDiagnostics.kt     Android Auto log, install details
    │   └── SystemAccess.kt          Commands, system services
    │
    ├── connection/              App ↔ server
    │   ├── ShellGate.kt             Server state, automatic start
    │   ├── ShellClient.kt           Server calls
    │   ├── AdbStarter.kt            Built-in ADB client: pairing, server launch
    │   └── WifiNetworks.kt          Allowed Wi-Fi networks
    │
    ├── background/              Work while the car is connected
    │   ├── CarConnectionWatcher.kt  Connect / disconnect
    │   ├── PhoneScreenKeeper.kt     Locked phone: system awake, panel dark
    │   ├── ThermalGuard.kt          Temperature watch
    │   ├── CarEvents.kt             Events for the car screen
    │   ├── CarForeground.kt         Bring AA Cast to the front on connect
    │   ├── CarEntryMode.kt          Template launcher or CarActivity fallback
    │   ├── AaDiagnostics.kt         Android Auto diagnostics
    │   └── Notifications.kt         Notification channels
    │
    ├── media/
    │   ├── VideoStore.kt            Videos on the phone
    │   └── SharedVideo.kt           Pending video sent from the phone
    │
    └── car/                     Car display
        ├── SecondScreenCarAppService.kt  Template entry
        ├── SecondScreen.kt               Template car screen
        ├── CarActivity.kt                Fallback activity
        ├── CarController.kt              Logic shared by both car surfaces
        ├── CarApps.kt                    Known apps, picker order
        ├── AppPicker.kt                  App picker list (both surfaces)
        ├── SurfacePicker.kt              App picker on the template surface
        ├── VideoListScreen.kt            Video list for the Samsung player
        ├── display/
        │   ├── DisplayLink.kt            Car surface ↔ virtual displays
        │   ├── Pane.kt, PaneLayout.kt    Video / Maps windows and layout
        │   ├── AppWatchdog.kt            Moved or crashed apps
        │   ├── OutputRecovery.kt         Invalid car surface recovery
        │   ├── SurfaceOverlay.kt         Own views above the virtual displays
        │   └── SecondRenderer.kt         OpenGL compositing to the car surface
        ├── input/
        │   ├── TemplateGestures.kt       Template gestures → touches
        │   └── ActivityTouches.kt        Real touches in the fallback activity
        └── views/
            ├── CarViews.kt               Shared car view elements
            └── ListOverlay.kt            Scrollable list (app picker, videos)
```
