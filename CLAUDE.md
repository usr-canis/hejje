# Hejje: how to work on it

Android app (Kotlin, Jetpack Compose) that records drives and shows them on maps.

Hejje will always be free and open source: no ads, no paid features. Data that is free for non-commercial use may be used, with credit.

## Starting a drive
- Drives start on the vehicle's Bluetooth or by hand. Nothing else: no activity detection, no geofences.

## Look
- One spacing scale: 8, 16, 24 dp inside a card; 28 dp above every section and card on a page. No one-off gaps.
- Every left and right edge on a page sits on `ScreenPadding`: text, chips, icons (the icon, not its touch area), the map credit.
- Reuse the shared pieces (`SectionTitle`, `InfoTitle`, `StatTile`) before making new ones.

## Trip maps
- A drive's own map shows the light and weather it had (`DriveLight`), not the app's theme. No time or weather pill on it.
- In dark mode the day on it is dimmed to about half, with light names and a dark route outline; the night stays as it is.
- It stays flat, seen from above, with depth: shaded hills and shadows by building height. No tilt, no 3D buildings.
- The land is what satellites saw in the 16 days of the drive (`LandCover`, tiles from NASA): kind of land and how green. Without it, the usual season for that place (`Season`).
- The land is colour only, blended softly: no drawn shapes of woods, farms or towns on it, and no treetops.
- Hills and the satellite's land come in last, after the drive is drawn.
- The whole map is lit, at every zoom, by the sun's true height at each place at the moment the drive was nearest. No fade to a plain map, no edges.
- The day and night slider (`PartSlider`) sits in the top row, only when the drive had both: Whole trip, then each day and night. The chosen part stays bright on the map, which takes its light. Parts under 30 minutes join their neighbour. The figures below stay for the whole trip.
- Street lights are soft: about half as bright as they could be, small streets only when zoomed in.
- Full screen is one button, bottom right, that also shrinks it. The map credit stays just left of it.
- One recentre button on every map that can be moved, just above the full screen button; it shows only once the map was moved.
- The route's line is there from the first moment; the map comes in behind it. On a round trip the two flags lean apart.
- The trip page is a sheet over the map (`PullSheet`): up, middle, or down with only the trip's name showing. The map never changes size while it moves.
- Order on it: name, date and vehicle, six figures, tags, note, timeline, Compared to usual, Wildlife, speed, elevation, style, car, route, engine. Never change the order of a page unless asked to.
- Nothing heavy while a trip opens: work off the main thread, few corners in the night's outline.
- Every corner of a trip can be dragged to the middle; the map stops one trip's width beyond.

## Compared to usual
- Similar: both ends within 300 m, same direction, 80% of the same roads, same kind of vehicle; never as a passenger. The rules are in `Usual`.
- The fewer drives, the less it says. Neutral colours, no records, no badges.

## Wildlife
- Only on wild land (`Wildlife.stretches`), only records of the trip's month and the ones beside it, dated and well placed. Say "recorded near here", never that the user saw it.
- Each kind of animal recorded in a forest has its own mark, up to 5, scattered loosely in it (`Forest.places`). Never where it was recorded, not even the blurred place: the scatter does not know the records.
- No tiger stripes on trip maps, not on the land and not on the road: the stripes are the live map's Tiger skin only.
- The tiger first, then mammals before birds. Line drawings only (`AnimalIcons`): outlined for what others recorded, filled for the user's own.
- Own sightings are private: in backups, never in anything shared. No alerts about animals nearby, no lists to collect.
- Only whole squares (`Wildlife.CELL`) are asked for, private places left out, records without a licence dropped.

## Segments
- One page (`SheetPage`, the trip page's sheet over the map): picking, this drive's stats and all drives. No second page to see the stats.
- Both ends are dragged on the map and stay on the road of the drive shown. A tap never changes a segment that is already set.
- The flags stand exactly where the drawn line begins and ends.
- Another drive counts when it passes near enough to both ends: 5% of the segment's length, at least 40 m and at most 120 m (`Stretches.reach`).
- Times being compared show seconds under an hour (`Formatter.exact`). Removing one can be undone.

## Insights
- The time is chosen first, the vehicle below it. Everything on the page follows both.
- All roads driven (`RoadsScreen`): each road is drawn once (`DrivenRoads`), in three strengths: once, 2 to 4 drives, 5 or more. It takes over the time and vehicle chosen in Insights.
- The card in Insights is drawn without a map under it: no map engine inside a page that scrolls.

## Ask Engine (Analyse in the code)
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
- While recording, only: speed, distance, time, the road and the place. Never the engine's readings; they are recorded and shown on the trip's page. A warning (`WarningLine`: check engine, hot, battery, adapter lost) always shows, on the card and on the page also with the sheet down, and only while something is wrong. The timeline, speed and elevation stay in the sheet, pulled up.
- How well it records is four circles for GPS and four for OBD (`Signals`), wherever a recording shows: page, card, notification, widget. OBD only with an adapter.
- The page is the trip page's sheet over the map (`LiveScreen`). Down: speed, road and area. Middle: distance, time, Stop. Up: the drive so far.
- No navigation, and no Android Auto: both are gone for good.
- The vehicle is an arrow (`PuckView`), or the tiger if chosen in Settings › Maps › Live map (`liveTiger`, off at first). The map's look and the striped route are the same for both.
- One look, the tiger's, by day and by night (`LiveColors`). It turns dark at sunset where the vehicle is, not with the app's theme.
- Movement is continuous: the vehicle, the camera and the end of the drive line move together, never in jumps.
- It works only while looked at, and only there the screen stays on. It uses the recording's own positions.
- No road name lies on the drive's line: not the road driven, nor one that runs with it. The recording card's map has none.
- Inside a tiger reserve the area line says so, quietly: no sound, no pop-up.
- The usual view is zoom 17.5, tilted 50°; the tilt belongs to the zoom. The recentre button brings all of it back.

## The tiger
- If chosen, it is the vehicle on the live map, the recording card and, asleep, the parked card. Otherwise it is never made: no drawing, no thread. Where a phone cannot draw it, the arrow stands in.
- Its steps come from the real speed: walk, trot, run, one gait at a time. Standing it sits, grooms, looks round; parked it lies down and sleeps.
- One rule for its size on every map: `Tiger.size`. Never a size per screen.
- Its tail is its own. The route is plain tiger stripes, fixed to the road, that end a little behind it.
- It keeps its own time (`TigerView`): touching the map never changes its steps, and it stops when nobody looks.
- The body and the shaders are made from one model; `TigerTest` holds the movement to it. How, and what was learnt: `docs/tiger/README.md`.

## GitHub backup
- The device is the real copy; GitHub is where devices meet. Everything works offline. Rules and tests: `GithubBackup`, `TripJoin`, `SyncDevicesTest`.
- Nothing may be lost: between saving space and keeping data, keep the data. No force push, no cleared history, older backups always open.
- A deletion is never carried over to another device without asking, nor many at once to GitHub. If anything looks wrong, stop and change nothing.
- The database lists what changed (`changes`, by triggers); it is crossed off only once GitHub has it.
- Same part edited on two devices: the newest stays, the older one goes into GitHub's history first, and the person is told.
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
