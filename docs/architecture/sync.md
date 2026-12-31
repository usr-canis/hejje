# Backup and sync

How drives travel between phones, the desktop app and the private GitHub repository. Written before the
code; where the code taught something, the text was changed. The rules people see are in `CLAUDE.md`.

## Where it stood (1.4x, format 1)

- Each phone has `hejje.db` (Room, version 12). A trip is a row in `trips`, its processed drive in `segments`
  (gzipped JSON) and all that was recorded in `trip_raw` (gzipped JSON, a piece per hour).
- `GithubBackup` keeps one file per trip, `hejje/trips/<uuid>.json.gz`, plus `hejje/meta.json.gz` (places, saved
  segments, sightings, vehicles, settings) and `hejje/views.json.gz`. Triggers list changed trips in `changes`.
- Every device writes the same files. Two versions of a trip are joined three ways (`TripJoin`) against the last
  one both had; a push that loses the race starts over.
- `BackupManager` writes and reads the one-file backup (`*.hejje`), by hand or into a folder.

### Ways data could be lost or go wrong

1. **Phone clocks decide.** The newest edit is the one with the larger `System.currentTimeMillis()`. A phone with a
   slow clock loses every conflict, also with edits it made after seeing the other's.
2. **Two phones on one drive.** A trip that overlaps another by half in *time* was refused as a duplicate, wherever
   it was. Two people driving two cars at the same hour: one drive never arrived on the other phone.
3. **A deletion has no record.** It is the absence of a file. A phone whose base file was lost brings the trip back.
4. **An older app rewrites a newer file** without the fields it does not know. (Views got their own file for this.)
5. **Success was not checked** on the remote after the branch moved.
6. **A whole trip is sent again** for a changed note: raw readings and all.
7. **Restore writes straight into the live database**, trip by trip; one cut short leaves half of it.
8. **A database upgrade makes no copy first.**

## Format 2

GitHub is transport and backup. It is never the live database, and no `.db` file is ever sent.

    hejje-v2/devices/<device id>/manifest.json          small; the only file that is ever replaced
    hejje-v2/devices/<device id>/log/<n>-<sha256>.gz    what changed, in order; never changed again
    hejje-v2/devices/<device id>/data/<n>-<k>-<sha256>.gz   drives and raw readings; never changed again

**One writer per path.** A device writes only in its own folder, so a moved branch is never a conflict: the same
files go on top of the new head.

**Log file**: gzipped JSON lines. First a head (format, device, number, SHA-256 of the log file before it), then a line
for each data file (path, SHA-256, size, count, the ids in it), then one line per change. Log files are a chain, so
one that is missing or was swapped is noticed.

**Data file**: gzipped JSON lines, one drive body or raw piece each. Sealed at 4 MB (GitHub refuses 100 MB).

**Manifest**: format, device, name, number of log files, SHA-256 of the last one, totals.

**One commit per backup**: data files, log file and manifest are uploaded as loose blobs, then one tree, one commit
and one move of the branch, never forced. Cut short anywhere before that, nobody sees anything.

### Records

A record is (kind, id). Trips, places, saved segments, routes, sightings, moments, vehicles, tags, saved queries, devices.
Its state is a set of fields. A change is `(kind, id, field, value, clock)`.

| kind | id | fields |
|---|---|---|
| trip | its uuid | `drive`, `fit`, `raw`, `note`, `start`, `end`, `vehicle`, `tag:<name>`, `source`, `separate`, `deleted` |
| zone, road | from its coordinates' bits; random when that was used before | as in the one-file backup, one field per property |
| sighting | when it was added | the same |
| moment | a random id | the same |
| route | a random id | a road marked, renamed or hidden in My routes; those Hejje finds by itself are worked out on each device and never sent |
| view | its uuid | the same |
| vehicle | its number | the same |
| device | the device's id | name, model, settings |
| extra | the trip's uuid, a stroke and the kind | `v`: what was looked up about the trip (state, version, span, dates, blob, source); its body is a blob like a drive's. A Hejje that does not know it keeps it and passes it on |

Ids of places come from their coordinates so that two phones that already share a place through format 1 give it
the same id. Values stay text, so a field from a newer Hejje is kept and passed on untouched.

**Recordings never change.** `drive` points to a *body* by the hash of its content. Trimming or splitting makes a new
body and points to it; the old one stays in the repository. `raw` lists the raw pieces the same way. Matching a drive to the
roads is no edit: it goes in `fit`, which counts only while the GPS part underneath is the same. A recording that is
still going on is not in `trips`, so it is never sent.

A `fit` or an `extra` can be of the drive as it was cut for a while. A phone passes over what does not fit its trip, and
looks again when the trip is cut or put back. When one that does not fit was told last, the phone that has a fitting one tells
it again. What is noted but nowhere to be had any more (two phones looked the same up, one result stood for both, and the
other phone moves to a new repository) is dropped from the notes together with its mark, so what is here is told instead.

### Which edit wins

A hybrid logical clock: `(milliseconds, counter, device id)`, as text that sorts. A device's clock is never behind
anything it has seen or replaces, so an edit made after seeing another always beats it, however wrong the phone's time is.
Edits made without seeing each other: the larger clock wins; the same clock (never, but): the larger value. A phone whose
time is far ahead wins such ties until others have synced with it. That cannot be told from a real later edit.

Each change says which clock it replaces. If that is not the one it beats, both edited it: the person is told, and
both stay in the logs. Tags are one field each, so tags added on two phones both stay.

That is noted in `sync.db` until a run is over that can say it, so a run cut off, or one that only looked, loses none.

**Deletion** is the field `deleted`. No edit to another field undoes it, however late it arrives; only a new `deleted = 0`
does, which is written by Undo or by answering Keep. The person is still asked before something deleted elsewhere
goes here, and before many deletions leave this phone (rules in `CLAUDE.md`).

### Files that are gone

A log may speak of a data file that someone has since removed from the repository, with an old phone's folder say. Before a drive
is left out because it was sent already, its file is looked for; once a week every known file is. What is gone and still here
is sent again, and the others then look for it in the new place. A drive this version cannot read is counted as damaged and
left where it is; the others go on. "Verified" is said only when nothing waits any more, not after a part of a big backup,
and not while a drive is known that is in no file of this repository (it could not be read when it was to be sent). A device's
folder whose manifest is missing or cannot be read is counted as damaged.

### Device identity

A random id, kept in `sync.db` in Android's no-backup folder: neither a reinstall, a cloud restore nor a phone-to-phone copy
carries it. Should a copy happen all the same (root, an emulator image), the second one to send finds its own folder
ahead of what it remembers. It then takes a new id, and reads the old folder like any other device's.

## On the phone

**`hejje.db` is not changed.** No new version, no new column, no new trigger. All that sync needs is in a second
database, `sync.db`, which can be thrown away: it is made again from `hejje.db` and the repository.

*Changed from the plan*, which had ids and change records added to the main database by a migration. Reasons: trips already
have a uuid; a migration of the only copy of the drives is the riskiest step there is, and this one is not needed;
and with version 12 unchanged, the app from before still opens the database, so going back is possible.

`sync.db` keeps for each field its value, its clock, and `seen`: what `hejje.db` held when they last agreed.

- **Noticing edits**: a value in `hejje.db` that differs from `seen` is an edit made here, whichever part of the app made it.
  Bodies are compared by the row ids of their segments, which change whenever a trip is saved, so nothing large is read.
- **Taking over edits**: a value in `sync.db` newer than `seen` is written to `hejje.db`, if that still holds `seen`.
  Killed between the two, the next run finds both equal and only notes it. No transaction over two files is needed.

A run: notice edits; read the other devices' logs; pack what waits into files; send them; read back what GitHub
has; only then cross off; take over what is new. Killed anywhere, the next run goes on with the same files.

**The same drive on two phones**: at least half the shorter one's time shared, and close together all along (`SameDrive`). One that also
holds another drive (joined to it) is never the one left out. Both are
kept in the repository. A phone keeps its own in `hejje.db` and only notes the other, so no total anywhere in the app
counts it twice. If its own is deleted, the other one comes in. The desktop has both, marks them and counts one.

## Coming from format 1

`hejje/` in the repository is read and **never written again**. On its first run a phone:

1. writes everything into one file on the phone and reads it back (as before 1.45's first sync);
2. notes everything in `hejje.db`, with the times of edits known from before;
3. reads `hejje-v2/` of other devices, and whatever in `hejje/` it does not have yet;
4. sends its own folder.

A phone still on the old version keeps working with `hejje/`. What it sends there reaches the new phones; what they record
does not reach it until it is updated. Two-way translation was left out on purpose: two rules for conflicts working on
the same data can send edits back and forth. A trip that disappears from `hejje/` is not deleted elsewhere.

## What stops a sync

The repository is public; a manifest has a newer format (nothing is read or written; "update Hejje here"); the file list is
incomplete; the disk is nearly full; a drive is being recorded (goes on afterwards).

## Restore

On a phone: `hejje.db` and `sync.db` are copied while nothing is written; what is missing is downloaded, checked against its
hashes and written into the *copy*; then SQLite's integrity and foreign key checks, every trip that was there is still there, and
every new one has its drive. The copy takes the place of `hejje.db` the next time Hejje starts, before anything opens it, and only
if `hejje.db` still holds exactly what it did when it was copied: a drive recorded in between wins, and the restore is asked for again: the
page says so. A trip that is here but cannot be read is put back too, and its damaged bytes are kept in the app's `damaged` folder.
Places and the like count as something restored, also without a trip. The
database from before stays beside it (`hejje.db.before-restore`) until a later start and a verified backup. A backup in format 1
goes the same way. The one-file backup (`*.hejje`) is unchanged.

The desktop does the same with its library, at once, since nothing else has it open.

## Upgrades of `hejje.db` (`SafeDb`)

Version 13 (1.52.0) only adds `trip_extras` and marks every trip as waiting for each kind; no row there before is touched. Version 14 (1.53.0) only adds the empty table `moments`. Version 15 (1.54.0) adds the empty table `routes` and an empty column `hardSeen` to `trips`. Before Room
opens an older file: is there room for three more copies; copy the file and its write-ahead log; open the copy, check it, count rows and
key sums of every table, and write those down. Room then upgrades in one transaction. Rows and sums are compared, by the next start if this one
is cut off before; on any difference the copy goes back, the upgraded one is kept beside it, and
the next start shows a page that says so and starts nothing else. The same page shows when no copy could be made or read. The copy stays until a later start and a verified backup.

Android deletes a database file in which it meets a damaged page. `SafeDb` keeps it from that: what lies on other pages can still be read
and exported. One that cannot be opened at all stays too, and the next start says so.

## The desktop

A Gradle build of its own in `desktop/`, so that it cannot change how the Android app is built. It compiles the same source
files for the sync rules, the drives, their figures, and the phone's pages, with its texts, icons and font. What those pages
use of Android has small stand-ins in `desktop/.../standin`, under the same names, also for MapLibre's Android names, which
call MapLibre Native (`standin/maplibre`), so the phone's map code draws its maps. Only the frame around the pages, how they
are laid out in a wide window (`Beside.kt`), the backup page and SQLite's driver are its own. So a change to a shared page changes both apps: a file that is to be shared
may use nothing of Android beyond the stand-ins, and `desktop.yml` runs when one changes. Its library is one
SQLite file: the store above with every drive and raw piece in it, so it is also a complete second copy, plus one table for
the list, made from the rest. A trip deleted on a phone is hidden there and its recording is kept.

## Measured

On a laptop (8 cores, NVMe) with made-up drives (`Synthetic`: a fix and an engine reading a second) and a pretend GitHub without a
network. **None of it is from a phone**, which is several times slower. Again with `-Dhejje.scale=4400` and `ScaleTest`, `DeskScaleTest`.

Before: the real backup had 67 trip files, 3.2 MB (its `.git` 18 MB, for a changed note sent the whole trip again).

| One phone's code | 40 trips | 670 | 4,400 (5 years) | target |
|---|---|---|---|---|
| `hejje.db` | 5.6 MB | 81 MB | 485 MB | |
| list of all trips | 24 ms | 12 ms | 49 ms | 200 ms |
| opening the longest trip | 30 ms | 25 ms | 22 ms | 500 ms |
| looking for changes, none there | 46 ms | 12 ms | 30 ms | |
| first look at every trip | 2.8 s | 14 s | 62 s | |
| first backup, without the network | 4.3 s | 31 s | 142 s | |
| files, commits | 4, 2 | 24, 4 | 135, 14 | |
| largest file | 4.1 MB | 4.2 MB | 4.2 MB | GitHub: 100 MB |
| one changed note | 2 small files | 2 | 2, 46 ms | |
| everything onto an empty phone | 8.8 s | 50 s | 218 s | |
| restore on a new phone, checked | 4.1 s | | 219 s | |
| upgrade: copy, check, change, compare | 0.1 s | | 0.4 s | |
| memory in use afterwards (before: 77 to 89 MB) | 85 MB | 78 MB | 82 MB | flat |

All of it ran in a heap of 512 MB. Readings written every 5 ms while a sync ran: none lost, the slowest took 24 ms.
The list and the trip page were fast enough at five years, so neither their code nor any index was changed: every query above goes through an
index (`EXPLAIN QUERY PLAN` is printed by the test).

| The desktop, three phones | 2,010 trips | 13,196 (5 years each) | target |
|---|---|---|---|
| library file | 244 MB | 1.5 GB | |
| first page of the list | 5 to 8 ms | 4 to 7 ms | 200 ms |
| last page | 15 ms | 107 ms | |
| search | 15 ms | 28 ms | |
| opening the longest trip | 8 ms | 11 ms | 500 ms |
| first sync, without the network | 64 s | 336 s | |
| most memory during it, before 11 MB | 212 MB | 226 MB | flat |
| one changed note | 21 ms | 28 ms | |

## Not covered

- Two phones that never met may both have a vehicle number 2. They then become one vehicle, with the latest name. This was so before.
- A phone that is not updated does not see what updated ones record.
- After Delete all data with the backup on, a drive another phone recorded too comes in from there at the next sync, as its other trips do.
- A trip that cannot be read on a phone is not in its backup. The backup page says how many there are.
- A field whose edit was replaced before it was ever sent is not in the logs; only the latest is.
