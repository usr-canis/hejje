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
| **Honest figures** | Anything that can only be estimated is marked ≈, and figures that don't fit the vehicle are flagged instead of shown as fact. |
| **Every trip in detail** | Route map coloured by speed, a timeline of stops, linked speed, elevation and braking charts, cruising and top speed. |
| **Insights** | Week, month, year or all time: totals, highlights, a driving calendar, speed, idle and RPM bands, a map of all roads driven, and Segments you drive often. |
| **Car data (optional)** | A Bluetooth OBD-II adapter adds engine speed, coolant, fuel use and economy. Read-only. |
| **Share** | A picture of the trip, a PDF report, or a replay video of the route in 3D, with private places cut out. |

## What it does

### Recording
- Starts on a vehicle's Bluetooth (car audio, a helmet headset), or by hand from the app, the home-screen widget or the "Record drive" Quick Settings tile.
- Ends on Bluetooth disconnect or after standing still; each vehicle sets which.
- Started by hand with no vehicle's Bluetooth connected? The trip stays "Vehicle not set" and you're asked which it was. Nothing is guessed.
- If Android blocks a start in the background, a notification lets you start with one tap, and missed connections are caught up when the app next runs.
- A calm drive card while you drive: the route so far on a map, the speed, distance and time, the road and the place, and how good the GPS and OBD signals are. With an adapter, it warns you when the engine is hot, the battery is not charging or the check engine light is on.
- Speed comes from GPS plus the phone's motion sensors, so it reacts quickly and reads zero when you stop.

### Vehicles
- Add any number of cars, motorbikes, scooters and bicycles in **Settings → Garage**.
- Each trip shows its vehicle with an icon; change it, or mark yourself as passenger, from the trip page or while recording.
- On two-wheelers, lean in turns and braking force are worked out from GPS and marked ≈. A bicycle counts only hard braking and uses its own speed bands.
- Passenger trips leave out driving style and engine figures and stay out of Insights by default.

### Trips
- Map of the route coloured by speed, a timeline (start, stops of 15 minutes or more, finish) and a fluidity score.
- The trip's map looks the way the country did from above: the light and weather of that drive, and the forests, grassland and farmland around it as green as satellites measured them that season, with shaded hills and longer shadows from taller buildings.
- Speed, elevation and hard acceleration/braking charts linked to the map: tap or drag any chart to see where you were. Tap a braking point to see how hard it was, in g.
- Total and moving time, average, cruising (the speed you held longest) and top speed, idle time, speed and RPM bands.
- Tags (Commute, Errand, Road trip, Work, or your own) and notes.
- **Search:** places (start, end and on the way), notes, tags, dates ("12 oct", "last week") and distances ("over 50 km"), typos allowed, best match first. Press Search on the keyboard to find a place on the map and list the trips that went near it.

### Insights and segments
- **All roads driven** is one map of every road you took in the chosen time, stronger where you drove more often. Each road counts once. Tap a road to see its drives.
- Pick a period and step back through earlier ones; every section follows it. Filter by vehicle.
- Overview compared with the last period, highlights, a calendar, and when, how and where you drive.
- **Ask Engine** (the button at the top of Insights) answers your own questions, asked in SQL, as a chat: you send a query, the engine asks the database and brings back the answer. Leaving the page ends the chat; nothing of it is stored.
  - An editor with colours, line numbers, undo and suggestions as you type. A mistake is explained in plain words. **Schema** lists every table and column with its meaning and unit.
  - The answer shows itself as it fits: numbers, trips, charts that say what each figure and column is, or a map, and always as a table or raw. Tap a trip to open it, or a month, a place or a bar to see its trips.
  - **Near a spot:** choose a junction or a road on the map, and it is written into your query. Readings are 5 seconds apart, so a quick pass through a small circle is approximate.
  - Pin queries to keep them at hand (they are in your backups), change and send an earlier one again, start from examples, download the answer as a CSV, and copy or share the query.
  - Queries only read, on a copy of your trips, and stop at 5,000 rows or 10 seconds. What was not measured is empty, never zero.
- **Segments:** pick two points on a road to see that stretch's stats and compare every drive through it, to the second. Drag either end on the map to adjust it. Hejje also suggests stretches you've driven three or more times.

### Car data from an OBD adapter (optional)
- Works with Bluetooth OBD-II adapters (ELM327, Classic or BLE). Off by default; while off, nothing about it shows.
- Each adapter is checked step by step before use. Add one or several; each car, motorbike or scooter picks its adapter (two vehicles can share one) and keeps its own fuel type, engine size, highest RPM and fuel colours.
- Drives started by hand look for your saved adapters (3 tries each); the one that answers sets the vehicle. None answering: the drive is recorded without OBD.
- The car's wheel speed leads speed and distance, corrected against GPS. If the adapter drops, the drive carries on with GPS.
- Per trip: fuel used and economy (estimates), idling, RPM, warm-up, battery and the check-engine state. Time by RPM is split into fifths of each vehicle's highest RPM.
- **The engine** rests at the end of OBD trip pages and of Insights: scroll past everything to meet it. It shows its moods along the drive (tap one to see where) and says a few calm, true lines from the readings. It never appears for drives without the adapter.
- A sensor that stops answering during a drive has no value after about 15 seconds (up to a minute on a slow adapter), instead of repeating its last one (from 1.47.0 on; earlier trips keep what was recorded).
- Read-only: Hejje never clears fault codes or changes anything in the car.

### Extras
- **The map as it was:** a trip's map shows the light and weather of the drive: street lights at night, dawn, rain and mist where they were. A drive through day and night gets a slider that steps through each day and night of it. The trip page is a sheet over it: pull it up to read, down to fill the screen with the map.
- **Compared to usual:** once you've made a similar drive before, a trip says how it went against the others: longer or shorter, how much of that was standing still, the normal range, the best time to leave and the other routes you take.
- **Wildlife:** where a drive went through forest, scrub, grassland or wetland, it lists the animals people recorded near there at that time of year, and names the tiger reserves of Karnataka, Kerala and Tamil Nadu. On the map the animals stand loosely in their forest, never where they were recorded. You can add what you saw yourself; that stays on your phone and in your backups.
- **Replay video:** a short vertical video of any trip or part of one, made on the phone: a 3D view over real terrain with the real sky and weather of that hour, road and town names along the way.
- **Stop reminders:** name a stop after you park; later drives tell you when it's coming up.
- **Parked car:** where you left each vehicle and how long ago.
- **Live map:** it opens when a drive starts, or when you tap the recording card, and the drive draws itself on it in tiger stripes as you go, along the roads. An arrow is your vehicle; choose the tiger in Settings › Maps › Live map and it walks, trots and runs with your real speed, sits and grooms when you stop, and sleeps where you park. The map turns with you, goes dark at sunset, and names the road, the area and any tiger reserve you're in. Pull the sheet up for the timeline, speed and elevation so far. In a tunnel it runs on along the road. Your places and optional 3D buildings show on it.
- **Follow roads:** trip lines are fitted to the roads they were driven on, round their turns, roundabouts and ramps, and distance is measured along them; under flyovers and metro lines, where GPS is weak, they stay on the road being driven, and tunnels are drawn along their road; where no road fits (car parks, tracks, new roads) the GPS path is kept. The original GPS is always kept, and Settings › Maps › Follow roads switches it all back.
- **Home-screen widget:** this week's distance, where you parked and **Start drive**; while recording, the drive's distance and time and **Stop drive**.

<p align="center">
  <img src="docs/store/phone-4.png" alt="Trip timeline and speed chart" width="24%">
  <img src="docs/store/phone-6.png" alt="Garage" width="24%">
  <img src="docs/store/phone-7.png" alt="Segment across all drives" width="24%">
  <img src="docs/store/phone-8.png" alt="Drive card with OBD, dark theme" width="24%">
</p>

## Private by design

- No account, no ads, no analytics. Trips are stored only on your phone.
- **Private places:** add Home, Work and more. Routes near them are always hidden on shared pictures, videos, PDFs and GPX files, and can be hidden in the app too.
- What leaves the phone: requests for map tiles (and hill heights and NASA land tiles for trip maps), areas about 22 km wide sent to iNaturalist and GBIF for the wildlife of a trip, and, only if "Look up place names" is on, points sent to OpenStreetMap to find their names (never from inside a private place), and the text of a map search.
- Export everything to one file, import a backup or GPX, or delete it all from Settings.
- Pinned queries of Ask Engine are in the backup file as well. Hejje 1.46 and older ignore them.
- Optional automatic backups, both keeping each trip's vehicle:
  - to a folder on the phone (daily, weekly, monthly or by hand)
  - to a private GitHub repository of yours: send after each trip, daily, weekly or monthly, and optionally bring back what another phone or tablet of yours changed there (two-way sync; a device that connects for the first time gets the trips already there; deletions from there are only applied after you confirm). Only what changed is sent. Edits made on two devices are joined; when both changed the same thing, the newest is kept and the older one stays in GitHub's history. Every GPS and OBD reading is kept with the trip, from 1.45.0 on. Saved queries of Analyse are sent too. The access token is stored encrypted on the phone.

Full details: [Privacy policy](PRIVACY.md).

## Get it

- **Google Play:** coming soon.
- **Now:** download the APK from [Releases](https://github.com/usr-canis/hejje/releases).

Needs Android 8.0 or newer with Google Play services. During setup, allow location ("Allow all the time") and Bluetooth so drives can start on their own. Works in kilometres or miles, light or dark.

Version 1.47.0 changed the app's database. To go back to 1.46 you would have to clear the app's data, so make a backup first.

## Build it

Kotlin and Jetpack Compose. With JDK 21 and the Android SDK installed:

```sh
./gradlew assembleDebug        # debug APK
./gradlew testDebugUnitTest    # tests, including the screenshots in app/build/screens
```

The screenshots in [`docs/store`](docs/store) come from those screen tests.

### One-time setup: Play Store upload

The release workflow sends each release's bundle (`.aab`) to the Play Store's **internal testing** track. Test releases with a label (`1.3.0-auto`) stay on GitHub only. Until this is set up the upload step is skipped with a warning; the GitHub release still works.

1. In [Google Cloud Console](https://console.cloud.google.com/), create a service account and download a JSON key for it.
2. In [Play Console](https://play.google.com/console/) → **Users and permissions**, invite the service account's email and give it **Release to testing tracks** for Hejje Guruthu.
3. In the GitHub repository → **Settings → Secrets and variables → Actions**, add a secret named `PLAY_SERVICE_ACCOUNT_JSON` with the whole JSON key as its value.

The next release then appears in internal testing.

## Credits

Hejje is free software under the [GNU GPL v3 or later](LICENSE), with [a permission for Google Play services](LICENSE-EXCEPTION.md). It will always be free: no ads, no paid features.

Wildlife records by [iNaturalist](https://www.inaturalist.org) contributors and the publishers in [GBIF](https://www.gbif.org), under CC0, CC BY and CC BY-NC. The wordmark ಹೆಜ್ಜೆ uses the Mallige font (GPL v2, see [`third_party/mallige`](third_party/mallige)). Maps from [OpenFreeMap](https://openfreemap.org), data © OpenStreetMap contributors. Map labels use glyphs made from [Roboto](https://github.com/googlefonts/roboto-2) (Apache 2.0, licence in `app/src/main/assets/glyphs`).
