# Hejje Guruthu – Privacy policy

_Last updated: 30 December 2026_

Hejje Guruthu ("the app") records your drives on your phone. This policy explains what the app
does with your information. In short: **your trips stay on your phone**. There are no accounts,
no cloud storage, no analytics, no advertising and no tracking.

## What the app stores, on your phone only

- **Location while a drive is recorded**: GPS positions, speed and altitude, used to draw your
  route and work out distance, speed and other trip statistics.
- **Motion sensor readings** (accelerometer, gyroscope, gravity, barometer) while a drive is
  recorded, used to measure speed, braking, acceleration and turns more accurately.
- **Your vehicles** as you set them up in Settings › Garage: their names, types, and the Bluetooth
  names and addresses you choose for each (car audio, a helmet headset), so recording can start and
  stop when your phone connects to and disconnects from them. Each trip records which vehicle it was
  in and whether you were a passenger.
- **Readings from an OBD adapter**, only if you turn "Use an OBD adapter" on in Settings (it is off
  by default): the car's speed, engine speed, coolant and intake temperature, engine load, throttle,
  air flow, fuel level, battery voltage, the check-engine lamp and stored fault codes, the adapter's
  Bluetooth name and address, and the car's VIN (shown as its last four characters). They are used
  for speed, distance, fuel estimates and engine figures per trip. The app only reads from the car:
  it never clears fault codes or changes anything. Finding an adapter uses the "Nearby devices"
  permission, which is never used to work out your location.
- **Places you name** (for example home, work, or a food stop), their ratings, and notes and tags
  you add to trips.
- **Moments you mark** on a trip: the place, the time, what it was, and a name and note if you add them.
- **Queries you pin in Ask Engine**: their names and what you typed. They can hold names of
  places and positions, such as a junction you picked.
- **Where you last parked.**
- **Settings** and a short **activity log** of recording events, to help diagnose problems.

- **Details looked up for each trip**: the kinds of road, the landscapes, the wildlife others recorded nearby,
  the weather and the colours of the land. They are kept with the trip, so they need not be asked for again.

This information is kept in the app's private storage on your phone. The developer never receives
it. It is not shared with anyone unless you choose to share or export it yourself.

## Location in the background

The app can record drives automatically when your phone connects to your car, even when the app is
closed. For this it asks for location access "all the time". Location is used only while a drive
is being recorded, and only for the purposes above. A notification is shown whenever recording is
in progress. You can turn automatic recording off in Settings, or remove the permission in Android
settings at any time.

## What leaves your phone

The app uses the internet for these things only:

1. **Map tiles** from [OpenFreeMap](https://openfreemap.org), to draw maps. Like any web request,
   this tells the tile server your IP address and which map area is being shown. Every map also
   shows the hills: for those the app downloads terrain heights of the area shown from the
   [Mapzen terrain tiles on AWS Open Data](https://registry.opendata.aws/terrain-tiles/), in the same way.
2. **Place names** from the [Nominatim](https://nominatim.org) service of OpenStreetMap, to name
   where a trip started and ended, the areas it passed on the way, and the wild parts it went through. The app
   sends the coordinates of those points, but never of points inside a place you marked private. On the way that is
   one point every few kilometres; for a wild part it is one point, rounded to about 1 km. This happens in the
   background after a trip, and also for older trips whose names are still missing. When you press
   Search on the keyboard in trip search, it also sends the text you typed and the rough area
   your drives cover, in whole degrees (about 110 km) and without the places you marked as hidden, to find that place on the map; your trips are not sent. All of this can
   be switched off in Settings ("Look up place names").
3. **Weather on trip maps**: a trip's map shows the weather it had. After a trip, or when you open one, the app
   asks [Open-Meteo](https://open-meteo.com) once per trip, sending the date and the vehicle's rough
   position each hour, rounded to about 10 km, and keeps the answer on your phone. Hidden places
   are left out of the request. It can be switched off in Settings ("Weather on trip maps"); the light of
   day and night on the map is worked out on the phone and needs no request.
4. **Real land on maps**: every map shows the forests, grassland and farmland around it as green as satellites see them,
   and one day or night of a trip as they were at that time of year. The app asks NASA's [Global Imagery Browse Services](https://www.earthdata.nasa.gov/engage/open-data-services-software/earthdata-developer-portal/gibs-api)
   for map tiles about 150 km across or larger, for the 16 days of the trip, or those of today (and earlier ones when those are
   not published yet), and keeps them on your phone. Like any web request, this tells NASA your IP address.
   Your position and route are not sent, and nothing is asked after a trip that lies wholly in hidden places; opening a map asks for the wide area it lies in.
   It can be switched off in Settings ("Real land on maps"); maps then show the usual colours of the
   season, worked out on the phone.
5. **Wildlife on trips**, also after a trip: where it went through forest, scrub, grassland or wetland, the app asks
   [iNaturalist](https://www.inaturalist.org) and [GBIF](https://www.gbif.org) which animals were recorded
   there, for squares about 22 km across and three months of the year, and keeps the answer on your phone.
   Like any web request, this tells them your IP address. Your position, your route and the date are not sent,
   and hidden places are left out. It can be switched off in Settings ("Wildlife on trips"). Sightings you
   add yourself are kept on your phone and in your backups, and are never in anything you share.
6. **GitHub backup**, only if you turn it on in Settings with your own GitHub repository and access
   token. After each trip (or daily, weekly or monthly, as you choose), the app sends your trips
   (routes, times, notes, tags, vehicle, and every GPS and OBD reading recorded from version 1.45.0 on), places, vehicles, settings and the queries pinned in Ask Engine (which can hold place names and positions) to that repository on [GitHub](https://github.com), which you own and should keep
   private. Each backup's message there names your device's model, so you can tell your devices apart; your device writes in a folder named by a random number made for this purpose.
   If you also turn on bringing changes from GitHub, the app downloads from that same
   repository the trips, places, saved segments and routes, vehicles and saved queries another device of yours added or changed there
   (also once when you first connect a repository that already has trips);
   anything deleted there is only deleted on this phone after you confirm it. Before the first sync with
   version 1.45.0 or later, a full backup file is made on the phone, in Hejje's own folder; "Delete all data" removes it. The token is stored
   encrypted on your phone and is sent only to GitHub. Turning it off forgets the token; what is
   already in the repository stays there until you delete it on GitHub. Before every backup the app asks
   GitHub whether the repository is private, and sends nothing when it is not.

Items 3 to 5, the names of wild parts (item 2), and the map tiles that tell the kinds of road, are looked up in the background after each trip, and once
for trips recorded before version 1.52.0 (on Wi-Fi or mobile data), never during a drive. What was found stays with the trip on your
phone and goes into your backups. The landscapes come with the app: nothing is asked for them.

The **desktop app** talks to that repository and, for its maps, to the services under 1, 3, 4 and 5 above, in the same way
and with hidden places left out in the same way. Each can be switched off in its Settings, and "Fetch maps" switches them all
off. It asks nobody for place names. It keeps your trips in your home folder, what it fetched and Ask Engine's copy of your trips
in your cache folder, and the token in your keyring.

These services have their own privacy policies:
[GitHub](https://docs.github.com/site-policy/privacy-policies/github-general-privacy-statement),
[OpenFreeMap](https://openfreemap.org/privacy/),
[OpenStreetMap Foundation](https://osmfoundation.org/wiki/Privacy_Policy),
[Amazon Web Services](https://aws.amazon.com/privacy/), [Open-Meteo](https://open-meteo.com/en/terms#privacy),
[NASA](https://www.nasa.gov/privacy/), [iNaturalist](https://www.inaturalist.org/pages/privacy)
and [GBIF](https://www.gbif.org/terms/privacy-policy).

Nothing else is sent anywhere. The app does not contain analytics, crash-reporting or advertising
code.

## Live map

While a drive is recorded you can open its live map. It uses the positions the recording already has. Map
tiles come from OpenFreeMap, the same service the other maps use. Road and area names are read from those
map tiles on the phone; no address lookup is made for them. While the car is parked, the Trips page shows
a small map of that place, so opening the app asks OpenFreeMap for the tiles around it (kept on the phone
once loaded). "Forget this location" on the parked page removes that map until the next drive.

**Follow roads.** To fit trip lines to the roads, the app downloads OpenFreeMap map tiles of the
area each trip covers (after the trip, on any network, and once for older trips). Only tile numbers
are requested, like any map; your GPS points are never sent. Tiles that hold a place you marked private are not
asked for. The tiles are kept on the phone (up to
300 MB) and the fitting is done on the phone. Settings › Maps › Follow roads turns it off.

## Ask Engine

Ask Engine and its queries work on the phone, on a second copy of your trips' figures, positions, notes, tags and
places. This copy is in the app's private storage, is left out of Android's own backup, and queries can only
read it. Nothing is sent to work out a figure or a query. The map for choosing a spot loads map tiles like the
app's other maps.

A CSV file you download is written only to the place you choose. It holds what you asked for, which can include
place names, notes and exact positions; hidden places are not cut out of it.

A query you copy or share goes only where you send it. It can hold a place name or a position you wrote into it. What
you ask and the answers are gone when you leave the page; only queries you pin are stored.

## My routes

Which roads you drive again and again, and the figures of segments, are worked out on the phone. So that they need not be
worked out at every start, the way each trip went is kept once more in the app's private storage, left out of Android's
own backup and of Hejje's.

## Sharing, export and backup

You decide when to share a trip picture, a PDF report, a logbook or a GPX file, or make a backup. A PDF report of a trip
shows the moments you marked on it; a picture and a GPX file do not. A logbook names the places where trips started
and ended, except hidden ones, with your notes. To draw the map of a picture or a PDF, the app asks OpenFreeMap for the tiles of that area. Shared and exported
files go only where you send them. Automatic backups are written to a folder you choose, with a
random number in their name that tells this phone's files from another's. Backup files
also hold the queries you pinned in Ask Engine.

## Deleting your data

- **Settings → Delete all data** removes all trips, tags, places, saved segments and routes, sightings and
  the queries you pinned in Ask Engine from the phone, with the copy Ask Engine made of your trips, what was
  worked out about them for My routes and what was downloaded for them. Your vehicles and settings stay. With the GitHub backup on,
  they stay in your repository until you confirm on the GitHub backup page that they should go there too (its history keeps them).
- Uninstalling the app removes everything it stored.

## Children

The app is not directed at children.

## Changes

If this policy changes, the new version will be published at this address with a new date.

## Contact

Questions: use the contact email shown on the app's Google Play page.
