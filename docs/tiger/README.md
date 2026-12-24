# The tiger: how it is made, and what was learnt

If chosen in Settings › Maps › Live map, it is the vehicle on the live map, the recording card and the parked card; the arrow is the usual one. The rules to keep are in
`CLAUDE.md`; this is the why, for the next time it is tuned.

## Making it again

1. `python3 docs/tiger/body.py` (needs numpy and scikit-image): the body, from soft-joined shapes, to `tiger.json`.
2. `node docs/tiger/export.js`: `assets/tiger.bin`, `TigerShaders.kt` and `golden.txt` for `TigerTest`.

`tiger.js` is the model that was approved: gaits, resting poses, tail and shaders. The app's own copy of its
movement is `Tiger.kt`. Change both together: `TigerTest` compares them at 11 moments.

## What looked wrong, and why

| What was said | Cause | What fixed it |
|---|---|---|
| "Huge" | Drawn far larger than the old arrow | A size in metres and one rule for all maps (`Tiger.size`) |
| "Doing a pushup" | The body bobbed with the legs | Paws plant and push back; the back stays level |
| "Half baked" | Two gaits averaged at city speeds, so steps came out half as long | One gait at a time, changing within a second |
| Shape and proportions | Too round, head too large | Longer and leaner, deep chest, tucked belly, smaller head |
| Runs fast when touched | The map's touches drove its clock | Its own clock (`TigerView`) |
| "A lollipop" behind it | Stiff tail, rump wider than the waist, route joined to the tail | Hanging, swinging tail, fuller waist, a gap before the route |
| The z's far from its head | A fixed place on the card | They start at the head itself (`Tiger.crown`) |
| The stripes jump to its tail once a second | The line had the new position, the way ahead still the old one, so the line doubled back | Only what lies beyond the line's end is added (`onward`) |
| Too far out | Usual zoom 16.8 | 17.5, measured from the user's own pictures |
| Hind legs too far apart | They pushed off spread | Close under the body at push-off, open only as they swing forward |

## Where the movement comes from

- Walk and trot: film of tigers, seen walking and trotting away from the camera, and photos from behind.
- Run: slow-motion film of a **cheetah**, from the side and head-on. No usable slow film of a galloping tiger was
  found. A tiger is heavier and flexes its back less, so if the run looks wrong, look here first.
- The films and photos were only watched. Nothing of them is in the app or this repository.

## Known limits

- The paws move faster than the road does on screen: zoomed out as the map is, matching them exactly looks like slow motion.
- It needs OpenGL ES 2. Where that fails, `PuckView`'s arrow takes its place and "No tiger on this phone" is logged.
- Tests run without a graphics chip or the map engine: they draw an arrow (`LiveCanvas`). Only a phone shows the tiger.

## Still to be checked on a phone

- That it shows, and stays in place while the map moves, turns, tilts and is pinched.
- How warm the phone gets on a long drive. At rest it is drawn about 30 times a second, asleep about 12.
- That the app still opens quickly: the parked card starts the map engine soon after.
- The run at 50 km/h and more, seen from behind at the usual zoom.

## Where to tune

| To change | Look at |
|---|---|
| Speeds at which it changes gait | `FASTER`, `SLOWER` in `Tiger.Mind` |
| Steps a second | `pace` in `Tiger.Mind` |
| Size | `Tiger.size` |
| Gap to the route | `ROOM` in `LiveMap` |
| Usual zoom and tilt | `DEFAULT_ZOOM`, `MAX_TILT` in `LiveMap` |
| Stripes on the road | `stripeGap` in `LiveMap`, `STRIPE` in `LiveMapStyle` |
| When the map turns dark | `LiveColors.night` |
