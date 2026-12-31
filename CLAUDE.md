# Hejje: how to work on it

Android app (Kotlin, Jetpack Compose) that records drives and shows them on maps.

Hejje will always be free and open source: no ads, no paid features. Data that is free for non-commercial use may be used, with credit.

## Starting a drive
- Drives start on the vehicle's Bluetooth or by hand. Nothing else: no activity detection, no geofences.

- A drive keeps its own time (`DriveClock`): a clock changed on the way changes nothing in it.
- A drive started by hand can be paused (`Pauses`): paused counts as parked, and the pause ends by itself once the vehicle drives. With Bluetooth there is no button.
- What cannot be written or saved is told at once, and tried again. Positions too poor to draw are kept.

## Only what was recorded
- Hejje logs and shows. It never predicts, never advises and never invents: no best hour, no "leave by", no guess at what happens next. What was driven is told as it was, with how many drives it rests on.

## What was not measured
- `Coverage` says what a trip does not know: time without GPS, a stretch nobody recorded, hard braking that could not be seen, a check engine light that was not read. It is told apart from standing still, from none and from "Off".
- An average says over what time it was made ("Avg moving").
- What is worked out is marked ≈, never "est.".
- Cruising is a speed held for at least 40% of the driving; otherwise "No steady speed".
- Hard events count only on drives, and over the distance, where they could be seen (`TripEntity.hardSeen`): null is not known, 0 is none.
- A trip's time (`driveMs`) is moving and standing still. Parked between two parts of a trip, such as a night, is never added to it: "Time / parked", beside each other in one tile. The word "rest" is not used for it.

## Look
- One spacing scale: 8, 16, 24 dp inside a card; 28 dp above every section and card on a page. No one-off gaps.
- Every left and right edge on a page sits on `ScreenPadding`: text, chips, icons (the icon, not its touch area), the map credit.
- Places the person hides are called "hidden places", never "private place".
- Reuse the shared pieces (`SectionTitle`, `InfoTitle`, `StatTile`, `Pick`, and in `Shaped`: `PageHead`, `RowOf`, `ListRow`, `ShapeMark`, `MainButton`, `TonalButton`) before making new ones. Every page is made of them.
- One look (1.53): warm orange, Inter, light and dark, no colours from the wallpaper. The bar at the bottom is Trips, My routes, Insights, Ask, and Start beside it; only the chosen one shows its name. Settings and Search are at the top of Trips.
- Several trips are picked in the list with a long press and joined in one step, with one Undo (`Joining`).
- Said once and quietly: trips that have no second copy (after 10 trips or two weeks), and under a trip's figures a check engine light or fault code the drive before did not have (`NewFaults`).
- The top card on Trips keeps its map. Nothing weekly on it: the week is on its widget. Parked, it says where and since when, and one button takes you back there.
- Three widgets, each with one job: This week, Drive, Parked. The Drive widget follows the recording (`HejjeWidget.shown`): it is never left saying Start during a drive.
- The timeline begins with the drive as one line (`DriveWave`, `WaveLine`): waves where it moved, straight where it stood, dots parked, and what was not recorded shown as such.
- One field to write in (`Field`), filled.
- One word button (`TextAction`), one dialog (`HejjeDialog`), one title for a sheet (`SheetTitle`), one bar for progress (`ProgressBar`), one look for sliders (`sliderColors`). Never Material's own beside them.
- A figure is never parted from its unit where it fits on a line (`together`). Whatever is tapped is at least 48 dp.
- Shares of a whole (speed, RPM, roads, land, places, tags) are one bar and under it a list with colour, name, share and value (`ShareBars`; `ShareList` where a part leads to its trips). Never a bar for each. No fixed number of parts: every one has its colour (`Palette.kinds`), slivers are together as "others", which opens (`Parts`).

## Trip maps
- Every map, wherever it is, lies on the real land with its greens, water and shaded hills (`MapGround`, `MapLand`): trips, segments, roads, search, places, parked, live, pictures and PDF. None is left plain (`MapGroundTest`).
- The whole trip follows the app's theme. Only a part of it, one of its days or nights, shows the light and weather it had (`DriveLight`). No time or weather pill on it.
- In dark mode the day on a part is dimmed to about half, with light names and a dark route outline; the night stays as it is.
- It stays flat, seen from above, with depth: shaded hills and shadows by building height. No tilt, no 3D buildings.
- The land is what satellites saw in the 16 days of the drive (`LandCover`, tiles from NASA): kind of land and how green. Without it, the usual season for that place (`Season`).
- The land is colour only, blended softly: no drawn shapes of woods, farms or towns on it, and no treetops.
- Hills and the satellite's land come in last, after the drive is drawn.
- The map of a part is lit all over, at every zoom, by the sun's true height at each place at the moment the drive was nearest. No fade to a plain map, no edges.
- The day and night picker (`PartPicker`) sits above the trip's name: Whole trip, then each day and night. A drive all by day or all by night has that one part. The chosen part stays bright on the map: the map first goes there (half a second), then the light it had comes up smoothly (under a second). Nothing is loaded for it: one style has the whole trip and all its parts, made ready ahead and unseen, and the map's own engine fades from one to the other (`LightLayers.turn`, `PartLightTest`). With animations turned off both are at once. Parts under 30 minutes join their neighbour. The figures below stay for the whole trip.
- Street lights are soft: about half as bright as they could be, small streets only when zoomed in.
- Full screen is one button, bottom right, that also shrinks it. The map credit stays just left of it.
- One recentre button on every map that can be moved, just above the full screen button; it shows only once the map was moved.
- The route's line is there from the first moment; the map comes in behind it. On a round trip the two flags lean apart.
- The trip page is a sheet over the map (`PullSheet`) with three views: mostly trip, both (a trip opens so), and mostly map with only the trip's name. A tap on the handle goes through them. The map never changes size while it moves. Every page over a map (`SheetPage`: routes, segments, roads, live, places) rests at the same three heights (`PullSheet.heights`): never heights of its own.
- Tapping or dragging any graph moves the map to that place. The graph stays under the finger: only the sheet's top edge moves.
- Fluidity is said with ≈ where less was measured, and "Not measured" only where nothing usable was, with the reason.
- Order on it: name, date and vehicle, six figures, tags, note, timeline, Compared to usual, Wildlife, speed, elevation, Road details, The land you crossed, style, car, route, engine. Never change the order of a page unless asked to.
- Nothing heavy while a trip opens: work off the main thread, few corners in the night's outline.
- Every corner of a trip can be dragged to the middle; the map stops one trip's width beyond.

## Compared to usual
- From 5 drives of the same kind of day on, a drive is compared with weekdays or with weekends (`Usual.sameDays`).
- All similar drives shows every one of them, also those after the trip it was opened from, and what they took by the hour they set off. No best time to leave: that would be advice.
- Similar: both ends within 300 m, same direction, 80% of the same roads, same kind of vehicle; never as a passenger. The rules are in `Usual`.
- The fewer drives, the less it says. Neutral colours, no records, no badges.

## Wildlife
- Only on wild land (`Wildlife.stretches`), only records of the trip's month and the ones beside it, dated and well placed. Say "recorded near here", never that the user saw it.
- Each kind of animal recorded in a forest has its own mark, up to 5, scattered loosely in it (`Forest.places`). Never where it was recorded, not even the blurred place: the scatter does not know the records.
- No tiger stripes on trip maps, not on the land and not on the road: the stripes are the live map's Tiger skin only.
- The tiger first, then mammals before birds. Line drawings only (`AnimalIcons`): outlined for what others recorded, filled for the user's own.
- Own sightings are private: in backups, never in anything shared. No alerts about animals nearby, no lists to collect.
- Only whole squares (`Wildlife.CELL`) are asked for, hidden places left out, records without a licence dropped.

## What is looked up about a trip
- Five kinds (`Extras.KINDS`): roads, landscapes, wildlife, weather, land colours. One row each in `trip_extras`, apart from the recording, with source and date. Pages read only from there.
- Looked up once (`ExtrasMaker`), after the drive (`ExtrasWorker`): never during one, newest first, on Wi-Fi and mobile data. Backed up and synced.
- Waiting, found and nothing found are three things. No answer (an `IOException`) is never "nothing found". What is not known is not shown.
- A saved result goes only when a new one is there in full, also after a trim, split or join.
- Raise `Extras.VERSION` only when results of before are wrong: every trip is then looked up again.
- Landscapes only from 100 km on, and only where they change. What has no name on that map is a part of its own, "Not named". No rock, soil, river basins, paved or unpaved, speed limits or tolls: no source is good enough.
- Fault codes come with the app (`codes.txt`). A maker's own code is said to be one, never guessed.

## Moments
- One tap keeps the place and time (`MomentStore`): in the notification and on the live map. What it was can be said later.
- Kinds: Food, Tea or coffee, Fuel, View, Car trouble, Road blocked, Other. A word of the person's own is a kind of its own from then on. Never the word "Noise".
- They are on the trip, on its map and in Search; no page of their own, no reminders near a place.
- Private like sightings: in backups, and in nothing shared but the person's own trip PDF, those in hidden places left out.

## Sharing
- The share page (`SharePage`) shows what goes out before it does: picture, PDF, GPX. Maps on paper and pictures are always light, town names only (`PaperMap`). Without tiles the plain route stands there, and the PDF says so.
- The logbook (`Logbook`) is a PDF or a CSV for any two dates, a vehicle and a tag. The purpose is the trip's note, or –. A trip with missing GPS is marked. No signatures.

## Segments
- One page (`SheetPage`, the trip page's sheet over the map): picking, this drive's stats and all drives. No second page to see the stats.
- Both ends are dragged on the map and stay on the road of the drive shown. A tap never changes a segment that is already set.
- The page says the usual time first, then all drives by time (`AllDrives`, the one looked at is the sun) and the parts of the day.
- The flags stand exactly where the drawn line begins and ends.
- Another drive counts when it passes near enough to both ends: 5% of the segment's length, at least 40 m and at most 120 m (`Stretches.reach`). A stop with the engine off is left out of its time and shown as parked; a way driven unrecorded ends it (`Stretches.runs`).
- Times being compared show seconds under an hour (`Formatter.exact`). Removing one can be undone.

## My routes
- The tab after Trips: the roads driven again and again, and below them the segments. Segments are nowhere in Insights.
- A route: both ends within 300 m, same direction, same kind of vehicle, never as a passenger. It is listed by itself after 5 different days within 2 months, or marked by hand from one drive on. It can be named and hidden.
- 80% of the same roads is the same road. Below that it is another road of the same route, with its own distance, time and figures: never averaged together.
- "Usually" is the middle drive, from 3 drives on. No best time, no records, no badges, no advice. A drive with a good part missing is left out of the times, and the page says how many.
- What it is and how it is worked out: `MyRoutes`, `RouteBook`. Only what a person did to a route (marked, named, hidden) is stored, backed up and synced.
- It is there at once, also right after a start (`WaysTest`): each trip's way is read from its recording once (`Ways`), the names of its roads and the figures of segments are kept as well (`RouteBook`, `SegmentBook`), in `worked-out/` on the phone. Only copies: thrown away whenever they are damaged, gone with "Delete all data", in no backup. Raise their `VERSION` when `Course.of`, `Coverage.patchy`, `SegmentFinder` or `Stretches` come to another result.

## Trips over several days
- Both dates on the card and the page, a heading for each day in the timeline, and km and hours for each (`TripDays`).
- Totals in Insights count a trip whole, in the period it began in; the calendar, the bars and "Days driven" go by the day it was driven.

## Insights
- The time is chosen first, the vehicle below it. Everything on the page follows both.
- All roads driven (`RoadsScreen`): each road is drawn once (`DrivenRoads`), in three strengths: once, 2 to 4 drives, 5 or more. It takes over the time and vehicle chosen in Insights. Zoomed out it ends at the roads driven.
- Shares of tags are of the whole: a trip with two tags is a part of its own ("Commute + Work"), one without is "No tag"; places without a name are "Not named".
- Fuel (used, economy, standing still) says over how much of the distance it is known.
- The card in Insights is drawn without a map under it: no map engine inside a page that scrolls.

## Ask Engine (Analyse in the code)
- It is the tab Ask.
- A chat: a query in SQL is sent, the engine asks the database and brings the answer. It is never stored: leaving the page ends it, a visit to a trip or a map does not. Only pinned queries are kept, and backed up.
- The engine says only what is in the answer, without pronouns, and its face is what happened: calm, blank for nothing, worried for a mistake, labouring when it took too long. It moves only while a query runs, and is not seen when turned off in Settings.
- A pinned query or an example goes into the field; only Send asks.
- Every chart says what its figure is, which row the big number belongs to, and under it what the columns are (`QueryText.axis`, `named`).
- In the chat an answer shows its first rows; all of them are on a page of their own (`AnswerScreen`).
- The answer decides how it is shown (numbers, trips, chart, map); a table and the raw answer are always there. A look that says nothing about the answer is not offered.
- Rows lead to the trips behind them. `SqlTrips` asks the database for those trips and uses its answer only when everything else in it is the same as before. Unsure means no link, never a wrong one. The same goes for `SqlSpot` and the suggestions (`SqlHelp`).
- "As in Insights" is a query for the time and vehicle chosen there, written by `AnalyseSql`. It writes "last month" as dates that move with the day. `Analyse` in the tests works the same figures out in Kotlin; the two must agree (`AnalyseTest`, `AnalyseQueryTest`).
- Queries read `analyse.db` (`AnalyseDb`), a copy unpacked from the trips, one row for every 5 seconds. Only changed trips are read again. Nothing is written back, nothing is kept only there, and it may be thrown away at any time.
- Raise `AnalyseDb.VERSION` when its tables, its rows or how they are worked out change; the copy is then made again.
- Add up unrounded and round once, when shown. A ratio (speed, economy, RPM) is all of one divided by all of the other, never an average of averages.
- Missing is not zero: not known stays null and is shown as –.
- Litres and kilograms are never added in a query Hejje writes. A tie has no highest.
- Near a spot writes a circle into the query: only what was recorded inside it, or, for a query of trips alone, the trips that passed.
- Queries only read: one statement, `analyse.db` opened read-only, stopped after 10 seconds or 5,000 rows. The tables and columns people use are listed in `SqlText.TABLES`: saved queries depend on their names. Every one is explained in Schema (`query_columns`).
- Views saved in 1.47 (chosen from lists) stay as they are, for devices that still have it, and open as a query. Never rename a `Measure`, `Way` or `Split`, never change a default, only add. A view with something this version does not know is not opened, for its figures would be wrong.
- On GitHub they have their own file (`views.json.gz`), because an older Hejje rewrites `meta.json.gz` without what it does not know.
- A sensor that stopped answering has no value (`ObdPoller.MAX_AGE_NS`), and distance without a fuel figure does not count towards economy (`ObdTrack.fuelSeen`).

## Live map
- It comes up by itself when a drive starts, and when the app is opened during one. Back goes to the trips, and it stays closed until the app is opened anew.
- The recording card on Trips has a map of the whole drive so far (`LivePreview`); a tap on the card opens the page. No recording line, bar or dot anywhere else.
- While recording, only: speed, distance, time, the road and the place. Never the engine's readings; they are recorded and shown on the trip's page. A warning (`WarningLine`: hot, check engine, battery, adapter lost, in that order, each on its own line) always shows, on the card and on the page also with the sheet down, and only while something is wrong. The timeline, speed and elevation stay in the sheet, pulled up.
- Said aloud are only three things (`EngineVoice`): check engine light, hot engine, battery not charging. Calm words, three times at most in a drive, never during a call, nothing else ever.
- How well it records is a dot beside GPS and one beside OBD (`Signals`), on the page and the card: full is good, a ring is weak, coloured is none. OBD only with an adapter. Not in the notification: that says the distance, the time and the road (`Notifier.drive`, `RoadNow`, only while the screen is on), or since when there is no GPS. Its buttons stay.
- The page is the trip page's sheet over the map (`LiveScreen`). Down: speed, road and area. Middle: distance, time, Stop. Up: the drive so far.
- No navigation, and no Android Auto: both are gone for good.
- The vehicle is an arrow (`PuckView`), or the tiger if chosen in Settings › Maps › Live map (`liveTiger`, off at first). The map's look and the striped route are the same for both.
- One look, the tiger's, by day and by night (`LiveColors`). It turns dark at sunset where the vehicle is, not with the app's theme.
- Movement is continuous: the vehicle, the camera and the end of the drive line move together, never in jumps.
- It works only while looked at, and only there the screen stays on. It uses the recording's own positions.
- No road name lies on the drive's line: not the road driven, nor one that runs with it. The recording card's map has none.
- Inside a tiger reserve the area line says its name, quietly: no advice, no sound, no pop-up.
- The usual view is zoom 17.5, tilted 50°; the tilt belongs to the zoom. The recentre button brings all of it back.

## The tiger
- If chosen, it is the vehicle on the live map, the recording card and, asleep, the parked card. Otherwise it is never made: no drawing, no thread. Where a phone cannot draw it, the arrow stands in.
- Its steps come from the real speed: walk, trot, run, one gait at a time. Standing it sits, grooms, looks round; parked it lies down and sleeps.
- One rule for its size on every map: `Tiger.size`. Never a size per screen.
- Its tail is its own. The route is plain tiger stripes, fixed to the road, that end a little behind it.
- It keeps its own time (`TigerView`): touching the map never changes its steps, and it stops when nobody looks.
- The body and the shaders are made from one model; `TigerTest` holds the movement to it. How, and what was learnt: `docs/tiger/README.md`.

## GitHub backup
- The device is the real copy; GitHub is where devices meet. Everything works offline. How it works: `docs/architecture/sync.md`. Rules and tests: `sync/`, `PhoneReplica`, `PhoneSyncTest`, `ContentTest`.
- Each device writes only in its own folder (`hejje-v2/devices/<id>/`), and no file there is changed again but the manifest. `hejje/`, from before, is only read.
- What a newer Hejje wrote is kept and passed on; a newer format stops the sync. Raise `Manifest.FORMAT` only when an older Hejje would do harm with it.
- The desktop app shows the phone's own pages, built from the same files (`desktop/build.gradle.kts` lists them). After a change to one, run `cd desktop && ./gradlew test` and look at `desktop/build/screens`.
- A wide desktop window lays the phone's pages out anew (`App.kt`, `Beside.kt`), with the same figures, graphs, words and maps: `LocalPageBesideMap` puts a `SheetPage` beside its map, `beside` sets the sections of Insights in columns. Both are never set on a phone.
- `sync/` knows nothing of Android: the desktop app is built from the same files. A new field in a drive goes into `Content` too.
- `hejje.db` is copied and checked before an upgrade, and exchanged only before anything opens it (`SafeDb`).
- A damaged database file is never deleted: Android would, and `SafeDb` keeps it from doing so. Database health says what it read and what it cannot know, and changes nothing.
- Every edit of a trip reads and writes in one transaction (`TripRepository`), and so does saving a drive (`keep`): `RaceTest`.
- A backup into a folder is read back before anything older goes. Only this phone's own copies go, and never one with more trips.
- A trip that cannot be read is said to be missing from a backup. It is put back from a file or GitHub (`TripRepository.repair`), its damaged bytes kept aside.
- Nothing may be lost: between saving space and keeping data, keep the data. No force push, no cleared history, older backups always open.
- A deletion is never carried over to another device without asking, nor many at once to GitHub. If anything looks wrong, stop and change nothing.
- The database lists what changed (`changes`, by triggers); it is crossed off only once GitHub has it.
- Same part edited on two devices: the latest stays, by a clock that never runs behind what the device has seen (`Clock`); the other stays in the logs, and the person is told.
- A drive two devices recorded: both are kept in the repository, one is shown and counted (`SameDrive`), never leaving out one that holds another drive too.
- Git's words (push, pull, commit) only on the GitHub backup page and its notifications. Plain words elsewhere, and for deleting.

## Removed features
- Each gets a headstone in the graveyard at the bottom of About (`Grave`), newest first, with a marigold and a lit diya. Not the engine: he was reincarnated.

## Drawing drives on roads
- A line changes road only where the roads connect. Never a straight cut across a junction.
- A road above or below another is a different road; it is reached only by its ramp.
- Weak GPS means trust the road being driven. Good GPS clearly away from any road means off-road: draw the real path.
- Drifting GPS never draws a line that goes back and forth or hops between streets that do not meet (`RoadDriftTest`).
- What the GPS recorded is always kept, so matching can be undone. Bump `RoadSnap.VER` when matching changes.

## Before saying it is done
- Every matching or guidance fix gets a test that fails without it.
- Run `./gradlew :app:testDebugUnitTest :app:lintDebug`. Look at the pictures in `app/build/screens` after a change to a screen.
- Say what was not tried on a real phone or car.
- Update README, PRIVACY and `docs/play-store.md` when what they describe changes.
