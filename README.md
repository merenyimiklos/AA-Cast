# AA Cast

Android Auto app, amely egy kiválasztott appot (pl. YouTube, Samsung Videólejátszó, Chrome) egy **második, láthatatlan képernyőn** futtat, és azt mutatja az autó kijelzőjén. A telefon közben szabadon használható, akár lezárva, zsebben is.

> ⚠️ Vezetés közben videót nézni a KRESZ szerint tilos és veszélyes. A videókat hagyd az utasoknak vagy álló autóra.

Testvérprojekt: az **AA Mirror** (`../android auto file`) a telefon képernyőjét tükrözi. Az AA Cast ehhez képest:

| | AA Mirror | AA Cast |
|---|---|---|
| A telefon közben használható | ❌ ugyanazt mutatja | ✅ |
| Bármelyik app az autón | ✅ | ✅ (az **Appok az autón** listában választható) |
| Egyszeri párosítás (vezeték nélküli hibakeresés) | ❌ | ✅ |
| Képernyőrögzítés-engedély minden indításnál | ✅ kell | ❌ nem kell |

## Hogyan működik?

- Az app **navigációs appként** jelentkezik be az Android Autónál, így teljes, vezetés közben is elérhető rajzfelületet kap.
- Egy saját, **fejlesztői jogú szerver** (root nélkül) létrehoz egy második, virtuális képernyőt, és azon indítja el a kiválasztott appot. Ennek a képét rajzolja az app az autó kijelzőjére.
- Az autón végzett érintések közvetlenül a második képernyőre mennek.
- **Lezárt telefonnál** a rendszer a második képernyőt is elaltatná. Ezért amíg az autó csatlakozik, az app a telefon kikapcsolásakor ébren tartja a rendszert, és csak a telefon kijelzőjének paneljét sötétíti el. A telefon közben le van zárva.
- **Lecsatlakozáskor** a második képernyőn futó appok (YouTube stb.) a telefonra parkolnak, nem állnak le: újracsatlakozáskor ott folytatják, ahol abbahagyták (amíg a szerver fut).

## Beállítás (egyszer)

1. **AA Cast telepítése** (fordítás: lent).
2. Nyisd meg az **AA Cast** appot, és engedélyezd:
   - az értesítéseket (a párosításhoz, és szól, ha az app nem tud elindulni),
   - a videók elérését (a Samsung Videólejátszó videólistájához és a telefonról küldött videókhoz).
3. **Párosítás** (Wi-Fi-hálózaton): az AA Cast appban nyomd meg a **Párosítás** gombot. Megnyílnak a Fejlesztői beállítások: *Vezeték nélküli hibakeresés* → bekapcsolás → *Párosítás kóddal*. A megjelenő hatjegyű kódot az **AA Cast párosítás** értesítés **Kód beírása** gombjával add meg (a Beállításokat közben ne zárd be).
4. Android Auto: *Beállítások → Android Auto → 10× koppintás a Verzióra → ⋮ → Fejlesztői beállítások →* **Ismeretlen források** bekapcsolva.
5. **Gyári alsó sáv (appokkal):** telepíts KingInstallerrel (lásd Fordítás). A telefonos appban a „Gyári Android Auto sáv” sor mutatja, sikerült-e.

## Indulás: magától

Az AA Cast egy saját, fejlesztői jogú szerverrel dolgozik, amit a telefon vezeték nélküli hibakeresésén át indít.

- **Magától indul, amíg az autó csatlakozik:** a csatlakozáskor, Wi-Fi megjelenésekor és ha a szerver leáll. Autó nélkül nem nyúl a vezeték nélküli hibakereséshez, így nem kér engedélyt, és kikapcsolva is hagyja. Egy kis előtérbeli „készenlét” értesítés tartja életben a folyamatot. A hibakeresést az app az autó lecsatlakozásakor és a Wi-Fi elvesztésekor kikapcsolja (a szerver ettől tovább fut), így más hálózaton nem kérdez rá a rendszer. Sikertelen indításnál kb. 4 percig újrapróbálja, utána új Wi-Fi, újracsatlakozás vagy az **Újrapróbálás** gomb indítja újra.
- **Csatlakozáskor előtérbe:** bekapcsolva (alapértelmezett) az AA Cast magától megnyílik az autó kijelzőjén, nem kell az indítóból koppintani. A telefonos appban ki/be kapcsolható.
- **Wi-Fi kell az induláshoz.** Vezeték nélküli Android Autónál a telefon az autós adapter Wi-Fi-jén van, ez is jó. Az első alkalommal az autóban a telefon megkérdezheti, engedélyezed-e a hibakeresést ezen a hálózaton: válaszd a **Mindig** lehetőséget.
- **Engedélyezett Wi-Fi-k:** magától csak az AA Cast appban felsorolt Wi-Fi hálózatokon indul. Az első autós indítás hálózata magától felkerül, a lista az appban szerkeszthető (✕ törlés, + jelenlegi hozzáadása). Új hálózaton az autón az **Újrapróbálás** elindítja és felveszi. A Wi-Fi nevét az Android csak helyengedéllyel adja ki: ezt a szerver az indításkor magától megadja (a telefonon a helymeghatározás legyen bekapcsolva).
- **Elindulás után** a szerver a telefon újraindításáig fut, Wi-Fi nélkül is.
- Ha nem sikerül elindítani, az autón az ok és egy **Újrapróbálás** gomb jelenik meg, a telefon pedig értesítést küld.
- **USB-csatlakozáskor** (pl. kábeles Android Auto vagy számítógép) a telefon újraindíthatja a hibakeresést, és ezzel a szervert is. Az app ilyenkor magától újraindítja, ha van Wi-Fi.

## Használat az autóban

1. Indítsd el az **AA Cast** ikont.
2. Az első alkalommal megjelenik a **„Mi fusson az autón?”** választó. Később választó nélkül az utoljára használt app indul (vagy a telefonról küldött videó, ha van ilyen).
3. Az appválasztó (⌂) görgethető lista, vezetés közben is az összes bejelölt app elérhető benne. Az első helyen a legutóbb használt app áll, utána a telefonon beállított sorrend következik.
4. Hogy mi szerepeljen az appválasztóban, a telefonos AA Cast appban az **Appok az autón** gombbal választhatod ki: bármelyik telepített app bejelölhető, a bejelöltek pedig a ≡ jelnél fogva átrendezhetők. Alapból a lenti videós appok és a Térkép vannak bejelölve.

| Gomb (jobb felül) | Funkció |
|---|---|
| ← | Vissza (csak a fallback / sideload felületen; a sablonos AA gombsorban nincs, max. 4 gomb miatt) |
| ⏪ | 10 másodperc vissza |
| ⏯ | Lejátszás / szünet |
| ⏩ | 10 másodperc előre |
| ⌂ | Appválasztó |

- Ha az app a telefonra került (lásd: Telefon közben), a gombsor helyén a **Vissza az autóra** és a ⌂ gomb látszik.
- A gombokat az Android Auto kb. 10 másodperc után elrejti, egy koppintásra visszajönnek.
- Amíg a gombok látszanak, a kép arányosan kicsit kisebb (oldalt keskeny fekete sávval), hogy ne takarják. Elrejtésük után azonnal visszanő; a videó közben nem áll meg és nem tűnik el.
- **Osztott képernyőn** a kép a bal oldali kártyához igazodik.

### Térkép a videó mellett

- Az appválasztóban (⌂) a **Térkép** elem a futó videós app mellé, a bal harmadra nyitja a telefonos Google Térképet. A videó közben megy tovább.
- Ha még nem fut videós app, vagy a Térkép már látszik, a Térkép után megkérdezi, mi legyen mellette (így cserélhető a jobb oldali app).
- Egy videós app választása (akár a már futóé) ismét teljes képernyőt ad, a Térkép eltűnik. A már futó app ilyenkor nem indul újra.
- A Térkép mindig teljes magasságú, a gombok csak a videó fölött vannak. A ⏪ ⏯ ⏩ (és ahol van: ←) gombok a videóra hatnak.
- Az érintés oda megy, ahová koppintasz. A húzás abba az ablakba megy, amelyikbe utoljára koppintottál; ha 2 másodpercen belül koppintás után húzol, a húzás pontosan a koppintás helyéről indul.
- **Két ujjas csippentéssel nagyíthatsz és kicsinyíthetsz** (pl. a Térképen), abban az ablakban, ahol a két ujjad között van.
- Az Android Auto osztott nézetében (keskeny kártya) csak a videó látszik.
- Két app rajzol egyszerre, ezért a telefon jobban melegszik. Melegedéskor (42 °C) a Térkép magától kikapcsol; lehűlés után visszajön.
- **Tekerés:** a ⏪ ⏩ gombokkal 10 másodpercet ugrik. A csúszkát „koppints, aztán húzd” módon lehet húzni: koppints a csúszka gombjára, és 2 másodpercen belül húzd oldalra. A dupla koppintás nem működik.

### Támogatott appok

Bármelyik telepített app az autóra tehető (**Appok az autón** a telefonos appban). Az alapból bejelöltek, és amit tudni kell róluk:

- **YouTube**
- **Samsung Videólejátszó:** az autón a telefon videóinak listája jelenik meg, a kiválasztottat a Samsung lejátszó játssza le.
- **Saját fájlok:** a Videók mappából indított videó is az autón megy.
- **Galéria**
- **Chrome:** keresésnél **a billentyűzet a telefonon jelenik meg**, a beírt szöveg az autón látszó Chrome-ba kerül.
- **Netflix, Disney+, HBO Max, Prime Video:** a DRM-védett szolgáltatások **fekete képet adnak** (az appválasztóban is jelezve). Ez másolásvédelem, nem lehet megkerülni.
- **VLC:** helyi videókhoz.

### Videó küldése a telefonról

- A telefonon egy YouTube-videónál (vagy bármilyen YouTube-linknél, pl. üzenetben, böngészőben) nyomd meg a **Megosztás** gombot, és válaszd a **Lejátszás az autón** lehetőséget. Az autón a YouTube ezt a videót kezdi játszani.
- A telefonon tárolt videót (Galéria, Saját fájlok) ugyanígy küldheted: az autón a Samsung Videólejátszó játssza le. Csak a telefon médiatárában lévő videók küldhetők, és a videók elérését engedélyezni kell az AA Cast-ban.
- Ha az autón épp nem fut az AA Cast (pl. otthon küldöd), a videó az AA Cast következő autós megnyitásakor indul el. 12 óra után a küldés elévül.

### Telefon közben

- A telefont szabadon használhatod, zárolhatod, zsebre teheted, az autón közben megy a kép.
- Lezárt telefonnál a telefon kijelzője sötét marad. A **bekapcsológomb** első megnyomására megjelenik a lezárási képernyő, a következő kikapcsoláskor újra elsötétül.
- Ha egy appot (pl. a YouTube-ot) a telefonon is megnyitsz, az átkerülhet a telefonra, és az autón eltűnik. Az autón ilyenkor üzenet jelenik meg és egy **Vissza az autóra** gomb, ami ott folytatja, ahol tartott (az appválasztóban ugyanannak az appnak a választása is visszahozza). Ha a telefont lezárod, az app magától visszamegy az autóra.

### Automatikus védelem

| Esemény | Teendő |
|---|---|
| Akku 42 °C felett | Figyelmeztetés; ha a Térkép a videó mellett volt, **kikapcsol** (kevesebb hő). Lehűlés után visszajön |
| Akku 47 °C felett | A lejátszás leáll; lehűlés után **magától folytatja**, vagy az **Újraindítás** gomb |
| Az app összeomlik vagy a rendszer leállítja az autós kijelzőn | Magától újraindul (2 percen belül legfeljebb kétszer) |
| Az app átkerül a telefonra | Üzenet és **Vissza az autóra** gomb; a telefon lezárásakor magától visszamegy |
| Lecsatlakozás az autóról | A futó appok a telefonra **parkolnak** (YouTube stb. állapota megmarad), a második képernyő leáll. Újracsatlakozáskor visszajönnek |

## Ismert korlátok

- **Két autós változat, egy cél: a gyári AA alsó sáv.** A sablonos `CarAppService` adja a teljes gyári sávot (app launcher + dock). Az Android Auto ezt (TEMPLATE) csak akkor engedi az indítóba, ha a telepítő a Play Áruház *és* a telepítést a rendszer csomagtelepítője indította (pl. KingInstaller). Ilyenkor az app kikapcsolja a parked `CarActivity`-t, hogy az indító a sablonos utat adja. Sideload / sima `adb install` esetén a `CarActivity` marad (egyszerűsített sáv). A telefonos app mutatja, melyik út aktív. Csatlakozáskor a sablonos változat magától is elindulhat, ha az volt a legutóbbi navigációs app.

- A **hosszú nyomás** nem működik, mert az Android Auto ilyen eseményt nem küld.
- **Húzásnál** az Android Auto nem adja meg, hol kezdődött az érintés, ezért az app a kép közepéről indítja, vagy ha 2 másodpercen belül koppintottál, a koppintás helyéről. Ezért kell a csúszkát „koppints, aztán húzd” módon húzni.
- **Csippentésnél** az Android Auto csak a nagyítás mértékét adja meg, az ujjak helyét nem. Az app ezért két ujjat tesz le a középpont körül, és a nagyítás végét egy rövid szünetből veszi észre. Ha az ujjak a kép széléhez érnek, egy mozdulaton belül is újrakezdi, így a nagyítás nem akad el.
- A **dupla koppintást** az Android Auto túl lassan (700 ms+) továbbítja, a YouTube ezt két külön koppintásnak veszi.
- A **gombok elrejtését** az Android Auto nem jelzi, az app saját 10 másodperces időzítővel követi.
- A **görgetést és a hangot** a szimulátoron nem lehetett kipróbálni.
- A szerver **elindításához Wi-Fi kell** (az autós adapteré is jó). Wi-Fi nélkül csak a már futó szerver működik.
- Az Android Auto a **saját alsó sávját** és a gombsort nem engedi elrejteni, a gombok helyét és méretét sem lehet megváltoztatni.

## Hibakeresés

A telefonos appban a **Napló** gomb megmutatja az eseményeket (autó csatlakozás, második képernyő, szerver, hőmérséklet, hibák). A **Másolás** gombbal továbbküldheted.

| Hiba | Megoldás |
|---|---|
| Nincs ikon / nincs gyári alsó sáv | KingInstallerrel telepíts (Installed by: Play Store). A sima `adb install -i com.android.vending` újabb AA-n gyakran nem elég. Android Auto → Ismeretlen források. A telefonos appban nézd a „Gyári Android Auto sáv” sort. |
| „Párosítsd egyszer…” az autón | AA Cast app → **Párosítás** (lásd Beállítás) |
| „Nem sikerült elindítani…” az autón | Csatlakozzon a telefon Wi-Fi-hez (az autós adapteré is jó), majd **Újrapróbálás** |
| Fekete vagy álló kép | DRM-es app (Netflix stb.). Hibás autós felületnél az app magától új felületet kér; ha így sem jön át kép, üzenetet ír: lépj át egy másik appra az autón, majd vissza |
| Egy app nem indul | A Naplóban az „Indítás sikertelen” sor mutatja az okot |
| Az app eltűnt az autóról | Ha a telefonra került: **Vissza az autóra** gomb, vagy zárd le a telefont. Ha összeomlott, magától újraindul; kétszeri összeomlás után indítsd újra az appválasztóból. A Naplóban az „átkerült a telefonra”, „leállt” és „Appfigyelés hiba” sorok mutatják, mi történt |
| Megosztáskor: „Csak YouTube-link vagy a telefonon tárolt videó…” | Más linket nem lehet küldeni. Videófájlnál engedélyezd a videók elérését az AA Cast-ban; csak a telefon médiatárában lévő videó küldhető |
| A küldött videó nem indul az autón | A Naplóban a „Telefonról küldött videó indítása” sor utáni hibák mutatják az okot |

## Fordítás és telepítés

```sh
./gradlew assembleDebug
```

**Gyári AA alsó sávhoz** (ajánlott): az APK-t [KingInstaller](https://github.com/fcaronte/KingInstaller)-rel telepítsd (Installed by: Play Store; ha kell, Shizuku Trick). Minden frissítést így telepíts, különben visszavált egyszerűsített sávra.

Fejlesztéshez / fallback:

```sh
adb install -r -i com.android.vending app/build/outputs/apk/debug/app-debug.apk
```

A `-i` önmagában újabb Android Autón gyakran nem elég a sablonos indítóhoz (az indító a shell, nem a csomagtelepítő).

## Projektfelépítés

```
app/src/main/java/hu/tukor/aacast/
├── App.kt, Prefs.kt, EventLog.kt, Listeners.kt   Indulás, beállítások, napló, eseményfigyelők
├── MainActivity.kt          Telefonos képernyő: párosítás, engedélyek, Wi-Fi lista
├── CarAppsActivity.kt       „Appok az autón”: mi jelenjen meg az autós appválasztóban
├── ShareActivity.kt         „Lejátszás az autón” a megosztási menüben
├── LogActivity.kt           Napló és Android Auto diagnosztika
├── PairingReceiver.kt       Párosító kód beírása értesítésből
├── KeepAliveService.kt      „Készenlét” értesítés: életben tartja a folyamatot az autós induláshoz
├── BootReceiver.kt          Indulás a telefon újraindítása után
├── ShellBinderProvider.kt   Ezen át kapja meg az app a szervert (csak a shell hívhatja)
│
├── shell/                   A fejlesztői jogú szerver (app_process), külön folyamatban fut
│   ├── ShellServer.kt           Belépési pont: átadja a szolgáltatást az appnak
│   ├── ShellService.kt          A hívások szétosztása (Binder)
│   ├── ShellProtocol.kt         Híváskódok, kijelzőhelyek (videó, Térkép), feladatcsoport
│   ├── VirtualDisplays.kt       A második kijelzők
│   ├── ActivityStarter.kt       Appindítás a második kijelzőn
│   ├── TaskMover.kt             Feladatok lekérdezése, áthelyezése, parkolás lecsatlakozáskor
│   ├── InputInjector.kt         Érintés, két ujj, gombnyomás
│   ├── PhonePower.kt            Telefonpanel be/ki, ébren tartás, az elalvás oka
│   ├── SystemDiagnostics.kt     Android Auto napló és telepítési adatok
│   └── SystemAccess.kt          Parancsfuttatás, rendszerszolgáltatások
│
├── connection/              Az app kapcsolata a szerverrel
│   ├── ShellGate.kt             A szerver állapota és automatikus indítása
│   ├── ShellClient.kt           A szerver hívása
│   ├── AdbStarter.kt            Beépített ADB-kliens: párosítás, szerverindítás
│   └── WifiNetworks.kt          Engedélyezett Wi-Fi hálózatok
│
├── background/              Háttérfolyamatok az autós kapcsolat alatt
│   ├── CarConnectionWatcher.kt  Csatlakozás / lecsatlakozás kezelése
│   ├── PhoneScreenKeeper.kt     Lezárt telefon: rendszer ébren, panel sötét
│   ├── ThermalGuard.kt          Melegedésfigyelő
│   ├── CarEvents.kt             Események az autós képernyőnek
│   ├── CarForeground.kt         Csatlakozáskor az AA Cast előtérbe
│   ├── CarEntryMode.kt          Sablonos indító vagy CarActivity fallback
│   ├── AaDiagnostics.kt         Android Auto diagnosztika mentése
│   └── Notifications.kt         Értesítési csatornák
│
├── media/
│   ├── VideoStore.kt            A telefonon tárolt videók
│   └── SharedVideo.kt           A telefonról küldött, várakozó videó
│
└── car/                     Az autó kijelzője
    ├── SecondScreenCarAppService.kt  Sablonos belépés (gyári AA sáv)
    ├── SecondScreen.kt               Autós képernyő (sablonos)
    ├── CarActivity.kt                Fallback activity (egyszerűsített sáv)
    ├── CarController.kt              A két felület közös logikája: gombok, appválasztás, melegedés
    ├── CarApps.kt                    Ismert appok, appválasztó sorrendje
    ├── AppPicker.kt                  „Mi fusson az autón?” lista (mindkét felületen)
    ├── SurfacePicker.kt              Az appválasztó a sablonos felület képén
    ├── VideoListScreen.kt            Videólista a Samsung lejátszóhoz
    ├── display/
    │   ├── DisplayLink.kt            Autós felület ↔ második kijelzők: létrehozás, appindítás, küldött videó
    │   ├── Pane.kt, PaneLayout.kt    A két ablak (videó, Térkép) és elrendezésük
    │   ├── AppWatchdog.kt            Appfigyelés: telefonra került vagy leállt app
    │   ├── OutputRecovery.kt         Érvénytelen autós felület helyreállítása
    │   ├── SurfaceOverlay.kt         Saját nézet (pl. appválasztó) a második kijelzők fölött
    │   └── SecondRenderer.kt         A második kijelzők és a saját nézet képe az autóra (OpenGL)
    ├── input/
    │   ├── TemplateGestures.kt       Sablonos felület: koppintás, húzás, csippentés
    │   └── ActivityTouches.kt        Fallback activity: valódi (két ujjas) érintések
    └── views/
        ├── CarViews.kt               Közös nézetelemek
        └── ListOverlay.kt            Görgethető lista (appválasztó, videók)
```
