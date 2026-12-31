<p align="center">
  <img src="docs/store/feature-1024x500.png" alt="Hejje Guruthu" width="100%">
</p>

# Hejje Guruthu (ಹೆಜ್ಜೆ ಗುರುತು)

**Every drive, recorded on its own.** Get in the car and Hejje starts recording. Get out and the trip is saved: route, distance, time, speed and where you parked. You never have to open the app.

*Hejje Guruthu* means "footprints" in Kannada. Free, no account, no ads, and your trips stay on your phone.

<p align="center">
  <img src="docs/store/phone-1.png" alt="Drive card while recording" width="24%">
  <img src="docs/store/phone-2.png" alt="Trips" width="24%">
  <img src="docs/store/phone-3.png" alt="Trip details" width="24%">
  <img src="docs/store/phone-5.png" alt="Insights" width="24%">
</p>

## Highlights

| | |
|---|---|
| **Records by itself** | Starts when the phone connects to a vehicle's Bluetooth; ends when it disconnects or after standing still (15 min by default). Pocket or mount, app closed. |
| **Any vehicle** | A Garage for cars, motorbikes, scooters and bicycles, each with its own Bluetooth devices and settings. Mark a trip as passenger. |
| **Honest figures** | Estimates are marked ≈. What was not measured is said, never shown as zero or as "none". |
| **Every trip in detail** | Route map coloured by speed, a timeline of stops, linked speed, elevation and braking charts, cruising and top speed. |
| **Insights** | Week, month, year or all time: totals, highlights, a driving calendar, speed, idle and RPM bands, fuel, and a map of all roads driven. |
| **My routes** | The roads you drive again and again, found by themselves or marked by you: usual time, every drive, and any other road you take between the same places. Segments are here too. |
| **Car data (optional)** | A Bluetooth OBD-II adapter adds engine speed, coolant, fuel use and economy. Read-only. |
| **Share** | A picture of the trip on a light map, a printable PDF report, a GPX file, or a logbook of many trips as PDF or CSV. Hidden places are cut out of pictures, PDF reports and GPX files. |

## What it does

### Recording
- Starts on a vehicle's Bluetooth (car audio, a helmet headset), or by hand from the app, the home-screen widget or the "Record drive" Quick Settings tile.
- Ends on Bluetooth disconnect or after standing still; each vehicle sets which.
- Started by hand with no vehicle's Bluetooth connected? The trip stays "Vehicle not set" and you're asked which it was. Nothing is guessed.
- If Android blocks a start in the background, a notification lets you start with one tap, and missed connections are caught up when the app next runs.
- A calm drive card while you drive: the route so far on a map, the speed, distance and time, the road and the place, and a small dot each for how good the GPS and OBD signals are. The notification says the distance, the time and the road. With an adapter, it warns you when the engine is hot, the battery is not charging or the check engine light is on.
- When a drive ends with a check engine light or a fault code that was not there on the drive before, the notification and the trip say so.
- **Pause and Resume** for drives started by hand: paused time counts as parked, not as standing still. If you forget to resume, the pause ends once you drive off. With a vehicle's Bluetooth this is handled for you.
- **Mark moment**, one tap in the notification or on the live map, keeps the place and time of something on the way.
- Speed comes from GPS plus the phone's motion sensors, so it reacts quickly and reads zero when you stop.
- A drive survives Android ending the app, the phone running out of storage and a clock changed on the way. When something cannot be saved, a notification says so and Hejje tries again.
- Time without GPS, or driven while nothing recorded it, is shown as that and not as standing still.

### Vehicles
- Add any number of cars, motorbikes, scooters and bicycles in **Settings → Garage**.
- Each trip shows its vehicle with an icon; change it, or mark yourself as passenger, from the trip page or while recording.
- On two-wheelers, lean in turns and braking force are worked out from GPS and marked ≈. A bicycle counts only hard braking and uses its own speed bands.
- Passenger trips leave out driving style and engine figures and stay out of Insights by default.

### Trips
- Map of the route coloured by speed, a timeline (start, stops of 15 minutes or more, finish) and a fluidity score.
- Every map lies on the real land: forests, grassland and farmland as green as satellites see them, water, and shaded hills, in light and dark. A trip's map follows the app's theme. Choose one of its days or nights, and it shows the light and weather of that part, with the forests, grassland and farmland around it as green as satellites measured them that season, shaded hills and longer shadows from taller buildings.
- Speed, elevation and hard acceleration/braking charts linked to the map: tap or drag any chart to see where you were. Tap a braking point to see how hard it was, in g.
- Time, moving time, average while moving, cruising (the speed you held longest) and top speed, idle time, speed and RPM bands. Time parked between two parts of a trip, such as a night, is shown beside the time and never added to it.
- A trip over several days shows both dates, a heading for each day, and how far it went on each. Hold a trip in the list to select several and join them; one Undo brings them back.
- Three views, by pulling the sheet: mostly map, balanced, or mostly trip.
- **Moments:** food, tea or coffee, fuel, a view, car trouble, a blocked road, or a name of your own that is offered again next time. They are on the trip's timeline and map and in Search.
- Tags (Commute, Errand, Road trip, Work, or your own) and notes.
- **Search:** places (start, end and on the way), notes, tags, dates ("12 oct", "last week") and distances ("over 50 km"), typos allowed, best match first. Press Search on the keyboard to find a place on the map and list the trips that went near it.

### My routes and segments
- **My routes** lists a road once you drove it on 5 different days within 2 months: same two ends, same direction, 80% of the same roads. Or mark any trip as a route yourself, name it, or hide it.
- A completely different road between the same places is shown under the same route, with its own distance, time and figures.
- Each has its usual time, fastest and slowest, every drive, and the usual time by the hour you set off and by month. It says what happened and gives no advice.
- **Segments:** pick two points on a road to see that stretch's stats and compare every drive through it, to the second. A stop with the engine off still counts as one drive, and its time is left out. Drag either end on the map to adjust it. Hejje also suggests stretches you've driven three or more times.

### Insights
- Under it, the kinds of road you drove, the wild land you passed and the landscapes you crossed in that time.
- **All roads driven** is one map of every road you took in the chosen time, stronger where you drove more often. Each road counts once. Zoomed out it ends at your roads. Tap a road to see its drives.
- Pick a period and step back through earlier ones; every section follows it. Filter by vehicle. Fuel used, economy and fuel standing still are there with an OBD adapter.
- Overview compared with the last period, highlights, a calendar, and when, how and where you drive.
- **Ask** (its own tab) answers your own questions, asked in SQL, as a chat: you send a query, the engine asks the database and brings back the answer. Leaving the page ends the chat; nothing of it is stored.
  - An editor with colours, line numbers, undo and suggestions as you type. A mistake is explained in plain words. **Schema** lists every table and column with its meaning and unit.
  - The answer shows itself as it fits: numbers, trips, charts that say what each figure and column is, or a map, and always as a table or raw. Tap a trip to open it, or a month, a place or a bar to see its trips.
  - **Near a spot:** choose a junction or a road on the map, and it is written into your query. Readings are 5 seconds apart, so a quick pass through a small circle is approximate.
  - Pin queries to keep them at hand (they are in your backups), change and send an earlier one again, start from examples, download the answer as a CSV, and copy or share the query.
  - Queries only read, on a copy of your trips, and stop at 5,000 rows or 10 seconds. What was not measured is empty, never zero.

### Car data from an OBD adapter (optional)
- Works with Bluetooth OBD-II adapters (ELM327, Classic or BLE). Off by default; while off, nothing about it shows.
- Each adapter is checked step by step before use. Add one or several; each car, motorbike or scooter picks its adapter (two vehicles can share one) and keeps its own fuel type, engine size, highest RPM and fuel colours.
- Drives started by hand look for your saved adapters (3 tries each); the one that answers sets the vehicle. None answering: the drive is recorded without OBD.
- The car's wheel speed leads speed and distance, corrected against GPS. If the adapter drops, the drive carries on with GPS.
- Per trip: fuel used and economy (estimates), idling, RPM, warm-up, battery and the check-engine state. Time by RPM is split into fifths of each vehicle's highest RPM.
- **Engine voice warnings:** while driving, the phone's own voice calmly says when the check engine light is on (and what its code points to), the engine runs hot or the battery is not charging: three times at most in a drive, then it stays quiet. Off in Settings › Car data. It cannot see oil pressure, brakes or tyres.
- The intake air temperature over the drive is a chart in line with the others, for cars that report it without an air flow sensor (drives recorded from 1.45.0 on).
- **The engine** rests at the end of OBD trip pages and of Insights: scroll past everything to meet it. It shows its moods along the drive (tap one to see where) and says a few calm, true lines from the readings. It never appears for drives without the adapter.
- A sensor that stops answering during a drive has no value after about 15 seconds (up to a minute on a slow adapter), instead of repeating its last one (from 1.47.0 on; earlier trips keep what was recorded).
- Stored fault codes are explained in plain words, without internet. A code that only the car's maker knows is said to be one.
- Fuel figures are for petrol, diesel and CNG. For LPG, hybrid or electric vehicles choose "LPG, electric or other": speed, temperature and the other readings stay, and no fuel is guessed.
- Read-only: Hejje never clears fault codes or changes anything in the car.

### Extras
- **The map as it was:** choose a day or a night of a trip and the map shows it with its light and weather: street lights at night, dawn, rain and mist where they were.
- **Logbook:** any dates, a vehicle and a tag, as a PDF or a CSV: date, start, from, to, purpose, distance and time. The purpose is the trip's note. Trips with missing GPS are marked.
- **Compared to usual:** once you've made a similar drive before, a trip says how it went against the others: longer or shorter, how much of that was standing still, the normal range and the other routes you take. All similar drives also shows what they took by the hour you set off.
- **Road details:** how much of a drive was city, highway, main road and small road. **The land you crossed**, on drives of 100 km or more, names the landscapes in the order you passed them.
- **Looked up once, kept for good:** roads, landscapes, wildlife, weather and land colours are fetched after a drive, kept with the trip and in your backups, and shown without internet from then on. Older trips are filled in by themselves, on Wi-Fi or mobile data.
- **Wildlife:** where a drive went through forest, scrub, grassland or wetland, it lists the animals people recorded near there at that time of year, and names the tiger reserves of Karnataka, Kerala and Tamil Nadu. On the map the animals stand loosely in their forest, never where they were recorded. You can add what you saw yourself; that stays on your phone and in your backups.
- **Parked car:** where you left each vehicle and how long ago.
- **Live map:** it opens when a drive starts, or when you tap the recording card, and the drive draws itself on it in tiger stripes as you go, along the roads. An arrow is your vehicle; choose the tiger in Settings › Maps › Live map and it walks, trots and runs with your real speed, sits and grooms when you stop, and sleeps where you park. The map turns with you, goes dark at sunset, and names the road, the area and any tiger reserve you're in. Pull the sheet up for the timeline, speed and elevation so far. In a tunnel it runs on along the road. Your places and optional 3D buildings show on it.
- **Follow roads:** trip lines are fitted to the roads they were driven on, round their turns, roundabouts and ramps, and distance is measured along them; under flyovers and metro lines, where GPS is weak, they stay on the road being driven, and tunnels are drawn along their road; where no road fits (car parks, tracks, new roads) the GPS path is kept. The original GPS is always kept, and Settings › Maps › Follow roads switches it all back.
- **Home-screen widgets:** **This week**, **Drive** (start and stop) and **Parked**. Add them from Settings.

<p align="center">
  <img src="docs/store/phone-4.png" alt="Trip timeline and speed chart" width="24%">
  <img src="docs/store/phone-6.png" alt="Garage" width="24%">
  <img src="docs/store/phone-7.png" alt="Segment across all drives" width="24%">
  <img src="docs/store/phone-8.png" alt="Drive card with OBD, dark theme" width="24%">
</p>

## Private by design

- No account, no ads, no analytics. Trips are stored only on your phone.
- **Hidden places:** add Home, Work and more. Routes near them are always hidden on shared pictures, trip PDFs and GPX files, and can be hidden in the app too.
- What leaves the phone: requests for map tiles (and hill heights and NASA land tiles for trip maps), areas about 22 km wide sent to iNaturalist and GBIF for the wildlife of a trip, and, only if "Look up place names" is on, points sent to OpenStreetMap to find their names (never from inside a hidden place), and the text of a map search.
- Export everything to one file, import a backup or GPX, or delete it all from Settings.
- Pinned queries of Ask Engine are in the backup file as well. Hejje 1.46 and older ignore them.
- Optional automatic backups, both keeping each trip's vehicle:
  - to a folder on the phone (daily, weekly, monthly or by hand). Each file is read back, and an older one with more trips is never replaced by it
  - to a private GitHub repository of yours: send after each trip, daily, weekly or monthly, and optionally bring back what another phone or tablet of yours changed there (two-way sync; a device that connects for the first time gets the trips already there; deletions from there are only applied after you confirm). Each device writes only in a folder of its own, only what is new is sent, and a backup counts as done once GitHub was asked and has it. Edits made on two devices are joined; when both changed the same thing, the latest is kept, also when a phone's clock is wrong, and the older one stays in the repository. A drive that two phones recorded is kept from both and counted once. Every GPS and OBD reading is kept with the trip, from 1.45.0 on. Saved queries of Analyse are sent too. The access token is stored encrypted on the phone.
- A backup into a folder is read back before an older one goes, and trips that could not be read are named. A damaged trip is put back from a backup file or from GitHub.
- **Database health** (Settings › Backup) reads every trip and says plainly what is whole, what is not, and what it cannot know. It changes nothing.

Full details: [Privacy policy](PRIVACY.md).

## Read more

- [How to use Hejje](docs/guide.html): from the first start to a safe backup.
- [How Hejje works](docs/technical.html): what it receives, its state machines, the mathematics, sync and limits.
- [Backup and sync](docs/architecture/sync.md), and the [privacy policy](PRIVACY.md).

The first two are single pages: download them and open them in a browser.

## Get it

- **Google Play:** coming soon.
- **Now:** download the APK from [Releases](https://github.com/usr-canis/hejje/releases). Hejje does not tell you about new versions: choose Watch › Custom › Releases on GitHub to hear of them.

Needs Android 8.0 or newer with Google Play services. During setup, allow location ("Allow all the time") and Bluetooth so drives can start on their own. Works in kilometres or miles, light or dark.

**Before updating to 1.53, make a full backup file** (Settings › Backup › Export everything) and copy it off the phone. Versions 1.52.0 and 1.53.0 changed the app's database: an older Hejje cannot open it afterwards. The change is made on a checked copy. All tests ran on a computer; nothing of 1.53 was tried on a real phone or in a car before its release.

## Build it

Kotlin and Jetpack Compose. With JDK 21 and the Android SDK installed:

```sh
./gradlew assembleDebug        # debug APK
./gradlew testDebugUnitTest    # tests, including the screenshots in app/build/screens
```

The screenshots in [`docs/store`](docs/store) come from those screen tests.

### One-time setup: Play Store upload

The release workflow sends each release's bundle (`.aab`) to the Play Store's **internal testing** track. Test releases with a label (`1.3.0-beta`) stay on GitHub only. Until this is set up the upload step is skipped with a warning; the GitHub release still works.

1. In [Google Cloud Console](https://console.cloud.google.com/), create a service account and download a JSON key for it.
2. In [Play Console](https://play.google.com/console/) → **Users and permissions**, invite the service account's email and give it **Release to testing tracks** for Hejje Guruthu.
3. In the GitHub repository → **Settings → Secrets and variables → Actions**, add a secret named `PLAY_SERVICE_ACCOUNT_JSON` with the whole JSON key as its value.

The next release then appears in internal testing.

## On the desktop (Linux)

[`desktop/`](desktop) is Hejje laid out for a large window: the trips beside a big map in the drive's own light, with its graphs under it and its figures at the side; Insights in columns; and Ask Engine with its pinned queries, tables and maps next to the chat. The pages, figures, graphs and maps are the phone's own, from the same files, and a narrow window looks like the phone. It syncs with the same private repository. Tags, notes, places, vehicles, segments, sightings and pinned queries can be edited; there is a search with filters, restore, and export as CSV. Recording and the live map, trimming, splitting, joining and deleting trips, share cards and PDF are on the phone only. It keeps its own copy and works offline. How it all fits together: [`docs/architecture/sync.md`](docs/architecture/sync.md).

```sh
cd desktop
./gradlew run     # start it
./install.sh      # or put it in the applications menu
./gradlew demo    # with made-up drives and a pretend GitHub
./gradlew test    # tests, with pictures of every page in desktop/build/screens
```

It needs `secret-tool` (package `libsecret`) for the token. Its maps are drawn by [MapLibre Native](https://github.com/maplibre/maplibre-native) on the graphics chip; without one the drive is drawn on a plain ground. It is built with Java 25.

## Credits

Hejje is free software under the [GNU GPL v3 or later](LICENSE), with [a permission for Google Play services](LICENSE-EXCEPTION.md). It will always be free: no ads, no paid features.

Wildlife records by [iNaturalist](https://www.inaturalist.org) contributors and the publishers in [GBIF](https://www.gbif.org), under CC0, CC BY and CC BY-NC. The wordmark ಹೆಜ್ಜೆ uses the Mallige font (GPL v2, see [`third_party/mallige`](third_party/mallige)). Maps from [OpenFreeMap](https://openfreemap.org), data © OpenStreetMap contributors. Landscapes from [Natural Earth](https://www.naturalearthdata.com) (public domain). Land and greenness from NASA MODIS through [GIBS](https://www.earthdata.nasa.gov). Weather by [Open-Meteo](https://open-meteo.com) (CC BY 4.0). Map labels use glyphs made from [Roboto](https://github.com/googlefonts/roboto-2) (Apache 2.0, licence in `app/src/main/assets/glyphs`).
