# Timeline Plus

[中文](README.md) | **English**

An LSPosed / Vector module (libxposed API 101) that makes Google Maps Timeline
work, and record well, in region-restricted environments:

- **Enable Timeline**: reports a US carrier inside Google Play services, Google
  Services Framework and Google Maps, so GMS allows Location History and
  Timeline.
- **Fix the map offset**: in mainland China, converts locations and Timeline
  places in Maps to the GCJ-02 coordinates used by the local map tiles. Hong
  Kong, Macao and Taiwan are left alone.
- **Show the Timeline entry** (optional): forces "Your Timeline" into the Maps
  profile menu when the server hides it.
- **GPS for Timeline and track recording** (optional): the module app requests
  GPS in rounds in its own foreground service and records your movement.
  Timeline receives these satellite fixes too and records fuller routes, like
  keeping GPSLogger running in the background. This part doesn't need Xposed.

## Disclaimer

Spoofing carrier information likely violates Google's terms of service and
may put your account at risk. For personal study only, **no warranty**, use at
your own risk.

## Install

1. Download `TimelinePlus-<version>-release.apk` from [Releases](../../releases)
   and install it.
2. Enable **Timeline Plus** in LSPosed / Vector with this scope:
   - `com.google.android.gms` (Google Play services)
   - `com.google.android.gsf` (Google Services Framework)
   - `com.google.android.apps.maps` (Google Maps)
3. Reboot, or force-stop those three apps. Hooks install at process start.
4. Open Maps → profile picture → "Your Timeline".

The framework must support libxposed API 101 (for example LSPosed 2.x or
Vector 2.x).

## Settings page

Open it from "module settings" in LSPosed / Vector, or from the launcher icon.
A bottom navigation bar has four tabs:

| Tab | Contents |
| :--- | :--- |
| Tracks | Two pages at the top: "Timeline" is an AMap map with a draggable panel listing the day, "Movement" is the daily movement chart (see "Tracks tab" below) |
| Status | Whether the module is active, state, latest fix, session statistics and environment of GPS for Timeline; read-only |
| Settings | Force Timeline entry, the GPS for Timeline switch and options, track recording (recording distance, export, import) and clearing data |
| More | Timeline entry signature, launcher icon, about |

The launcher icon appears after the module is opened from LSPosed once and can
be hidden under "More". It is disabled in the manifest and enabled at run time,
so hiding it later doesn't make Android 10+ launchers show an "App info"
placeholder instead.

Settings live in the framework's Remote Preferences: the settings page writes
them, hooked processes only read them. Maps settings are read when Maps starts,
so force-stop Maps after changing them; GPS settings apply immediately.

## Carrier spoofing

In every process of the three Google apps these reads return spoofed values;
nothing else about telephony changes:

| API | Returns |
| :--- | :--- |
| `TelephonyManager.getSimCountryIso` / `getNetworkCountryIso` (and `ForPhone` variants) | `us` |
| `TelephonyManager.getSimOperator` / `getNetworkOperator` (and `Numeric`, `ForPhone` variants) | `310030` |
| `SubscriptionInfo.getCountryIso` | `US` (this API is specified as upper case) |
| `SubscriptionInfo.getMcc` / `getMccString` | `310` |
| `SubscriptionInfo.getMnc` / `getMncString` | `30` / `030` |
| `SystemProperties.get` for `gsm.(sim.)operator.numeric`, `gsm.(sim.)operator.iso-country` (with dual-SIM suffixes) | `310030` / `us` |

## Force the Timeline entry (optional, off by default)

**Problem**: on some devices (for example Xiaomi phones with China ROMs), Google
Play services already records Timeline on the device and Timeline is "on" in
the account, but Maps shows no "Your Timeline" entry, and the Timeline item in
Maps settings bounces back to the map.

**Cause**: the entry is controlled by a boolean in the server-provided
`ClientParameters`, which the server may not send in mainland China.

**What it does**: with **Force Timeline entry** on (Settings tab), the main Maps
process hooks the getters returning that config object and sets the flag to
`true`. When off, nothing is hooked. It only changes the Maps UI, not location
or recording, and doesn't make GMS record if Timeline is off on the device.
Force-stop Maps after changing it.

**Signatures**: the flag and getters are obfuscated and change with almost
every Maps update. The module uses the first match of:

1. What you entered in "Timeline entry signature" on the More tab.
2. The built-in table `xposed/src/main/resources/timeline_signatures.json`.
3. Otherwise it logs `force timeline entry: no matching signature` and hooks
   nothing.

The settings page loads the installed Maps and runs the same matching as the
hook: when a built-in signature matches it says none is needed and collapses
the input; otherwise it asks for a new one.

**Google Maps versions in the built-in table**:

<!-- signatures:start -->
<!-- Generated by scripts/signatures_doc.py from timeline_signatures.json; do not edit -->

| Google Maps version | Signature (paste into settings) |
| :--- | :--- |
| 26.50.01.1037654286 | `cexe\|I\|axwd.L,ndi.c` |
| 26.49.00.1032234246 | `cgfs\|J\|azbx.L,ncr.c` |
| 26.48.00.1027729593 | `cgdd\|J\|ayzf.L,nci.c` |
| 26.47.00.1022347503 | `cgcg\|J\|aywq.L,nbs.c` |
| 26.44.06.1006895251 | `cfrl\|J\|aylq.L,ngl.b` |
| 25.44.10.824313610 | `ccwd\|J\|axmz.getEnableFeatureParameters,mhm.b` |
<!-- signatures:end -->

Matching only checks that the obfuscated names exist with the right types, not
the version number, so versions missing from the table may still work.

**Extracting a signature for a new version**: `scripts/extract-signature.sh`
computes it from a Maps package offline. It needs the Android SDK
`build-tools` (`dexdump`, `aapt2`) and locates the config class, boolean field
and getters by proto field number 136, which survives obfuscation.

```bash
# base.apk or an APKMirror .apkm
./scripts/extract-signature.sh ~/Downloads/com.google.android.apps.maps_xxx.apkm
```

It prints two lines; either can be pasted into the signature box:

```
cgcg|J|aywq.L,nbs.c
[{"maps":"26.47.00","config":"cgcg","field":"J","getters":["aywq.L","nbs.c"]}]
```

Add `--write` to add the version to the built-in table; the script updates
`timeline_signatures.json` and the version tables in both READMEs. After
editing the JSON by hand, run `python3 scripts/signatures_doc.py sync`; the
`SignatureDocsTest` unit test checks they match. Get the Maps package with
`adb shell pm path com.google.android.apps.maps` and `adb pull`, or keep it in
the git-ignored `maps_apks/` directory.

## GCJ-02 offset correction

With a US carrier reported, Maps stops offsetting locations in China, but the
local map tiles use GCJ-02, so the blue dot and Timeline places end up
hundreds of meters off. The module corrects this in the Maps process only:

- `Location.getLatitude` / `getLongitude` return GCJ-02 coordinates.
- Timeline visit and trip points (`PlaceCandidate$Point`) are converted when
  constructed.
- GMS and GSF are not touched: what they upload and record must stay WGS-84.

The offset only applies in mainland China. Maps uses WGS-84 tiles in Hong Kong,
Macao and Taiwan, which are excluded by their administrative boundaries. The
boundary data comes from OpenStreetMap and lives in
`xposed/src/main/resources/region_boundaries.txt`. To refresh it:

```bash
python3 scripts/fetch_region_boundaries.py   # download from Nominatim and write the resource
git diff xposed/src/main/resources/region_boundaries.txt   # review boundary changes before committing
```

Geometry is simplified to 0.00005 degrees (about 5 m). See `NOTICE` for the
data license.

## GPS for Timeline (optional, off by default)

**Problem**: Timeline's location request inside Google Play services (GMS) is
low-power `BALANCED`, so GMS never turns GPS on for it, and Google network
location doesn't work in mainland China. Unless Maps navigation is running,
Timeline rarely gets a precise fix and commute routes come out patchy.

**What it does**: the module app requests `GPS_PROVIDER` updates **in rounds**
in its own foreground service (`RecorderService`, type `location`): turn GPS
on, turn it off once there is an accurate satellite fix, the accuracy retry
time runs out or the round times out, then wait one interval, woken by
`AlarmManager`. The system delivers every GPS fix to all passive listeners,
including the GMS fused location provider, which forwards it to Timeline's
client `current_semantic_location`, so Timeline gets these satellite fixes too.

- **GPS only**: no fused, Wi-Fi or cell positioning.
- An ongoing notification shows the state and the distance recorded in this
  session.
- Turning on GPS for Timeline asks for precise location (required), then
  suggests notifications and "Allow all the time". "Settings → Background"
  lists location, notifications, alarms & reminders and battery optimization,
  and tapping a row opens the matching system setting. On Xiaomi and similar
  phones, also allow Autostart and set the battery saver to "No restrictions".
- If the system stops the service, `START_STICKY` restarts it; after a reboot
  or an app update it resumes on its own (needs "Allow all the time" and
  Autostart). Opening the app also starts it if it isn't running.
- When off, no location is requested. Changes apply immediately, with no need
  to restart Google Play services. Settings live in the app's own
  SharedPreferences; when updating from an older version, the settings stored
  in the framework are copied over the first time the settings page opens.

**Options** (Settings tab):

| Option | Default | Meaning |
| :--- | :--- | :--- |
| Interval | 30 s | Wait after a round before the next, 15–3600 s |
| Keep GPS on | off | Keep the request between fixes; accuracy and timeout unused |
| Required accuracy | 40 m | End the round on a satellite fix at least this accurate; 0 ends on the first satellite fix |
| Accuracy retry time | 15 s | After the first position (including the system-assisted one), how long to wait for an accurate satellite fix; 0 ends on the assisted position |
| Round timeout | 60 s | Give up the round after this long; 0 = no limit |
| Only when moving | on | Pause GPS when the significant motion sensor didn't fire for two rounds in a row; resume as soon as it does (a single miss while walking slowly or waiting at a light doesn't interrupt tracking). Devices without the sensor keep tracking normally |
| Heartbeat while still | 0 (off) | Take a fix this often anyway while still |
| Recording distance | 10 m | Save a new track point only after moving at least this far from the last one, 0–1000 m (see "Track recording" below) |

There is also a shortcut to system location settings and "Reset to defaults".

**System-assisted position**: when the Xiaomi location layer receives a GPS
request, it first reports its network location (Wi-Fi and cell data for China)
as a gps fix, about ±30 m, before the satellites are working. GMS still
receives it and passes it to Timeline, but it must not end the round or the
satellites would never be used. It only counts as the first position; the round
then waits up to the accuracy retry time for a satellite fix and otherwise ends
as "system-assisted". Outdoors the first satellite fix took a median of 3 s
(9 s at the 90th percentile); indoors GPS stays on about 15 s per round.

**Track recording**: accurate satellite fixes (the one that ends a round, or every satellite fix when GPS is kept on) are saved as track points by these rules, based on GPSLogger's distance filter and OsmAnd's minimum displacement:

- Fixes without accuracy or worse than 100 m are not saved, nor are system-assisted positions.
- A point less than 5 s after the last saved one is not saved (with GPS kept on there is a fix every second).
- A point is saved once it is at least the recording distance or its own accuracy away from the last one, whichever is larger. Outdoors at 3–5 m accuracy the setting applies; indoors at 30 m you have to move 30 m, so drift while still isn't saved as a route.
- Without movement, a point is still saved once 10 minutes have passed since the last one, to mark how long you stayed. With the default settings GPS pauses while still, so turn on "Heartbeat while still" to keep marking stays.

Each point stores the time, WGS-84 coordinates, accuracy, altitude, speed, bearing and satellite count. The recording service writes it straight into the app's own database (`history.db`), where it is **kept forever**.

**Export and import** ("Settings → Track recording"):

- Export writes GPX 1.1, for all points or a date range, optionally zipped. Each day is one `<trk>`; a new `<trkseg>` starts when two points are more than 6 minutes apart (2.5 × the interval for long intervals). Coordinates are raw WGS-84; accuracy, speed and bearing go in `<extensions>` (namespace `https://github.com/markjoker/TimelinePlus/gpx/1`), which other apps ignore.
- Import reads GPX 1.0 / 1.1, or a zip of GPX files, including files from this module, GPSLogger, OsmAnd and Garmin. Only `<trkpt>` is read; points without a time or with invalid coordinates are skipped; a point whose time (to the millisecond) is already saved is skipped, so importing the same file twice adds nothing.
- Files are read and written through the system file picker, so the app needs no storage permission.

**Daily movement chart**: "Tracks → Movement" shows, in 15-minute slots, how far you moved (bars) and the running total (curve), plus the day's number of track points. Press or drag to inspect a slot; use the arrows or a quick horizontal swipe to change the day.

- Distance comes from track points: the straight line between two consecutive points counts toward the slot of the later one. It isn't counted when they are further apart in time than the gap above (subway, tunnel), so no long fake distances appear, at the cost of missing that stretch; nor when it isn't larger than the worse accuracy of the two (drift during a stay). It can differ from what Google Timeline shows.
- Versions before track recording only stored distance per 15-minute slot, without coordinates. For days without track points the chart shows that old data.
- "Settings → Other → Clear tracks and history" deletes all track points and the old data. The confirmation states how many points will be deleted, and its button only becomes active after a 3-second countdown.

**Tracks tab** ("Tracks → Timeline"): modeled on the Google Maps timeline, with the map on top and a panel you can drag up and down. Collapsed, the panel shows the date and the day's summary (distance, time moving, number of stays); pulled up, it lists stays and trips in time order. Tap one to highlight it on the map, tap again to see the whole day. Tap the date to pick any day. When GPS for Timeline is off or location permission is missing, a note above the map says no new tracks are recorded.

- **Stays**: starting from a point, all following points stay within 100 m for at least 5 minutes. GPS pauses while still, so a gap with no points whose two ends are close also counts as a stay. Two stays with less than 200 m of walking between them are merged. Movement confirmed by activity recognition (3 minutes or longer, going more than 25 m from the center of the stay) is listed as its own trip instead of being absorbed into the stay. There are no place names yet: looking them up would send coordinates to AMap's reverse geocoding service.
- **Trips**: points between stays are classified by speed: walking (< 8 km/h), running (8–12 km/h), cycling (12–25 km/h), in a vehicle (≥ 25 km/h, or the fastest 15% above 32 km/h). Pieces shorter than 3 minutes (traffic lights, jams) are merged into the longer neighbor. Speed alone can't tell fast running from slow cycling or a traffic jam from cycling; without activity recognition this is an approximation.
- **Activity recognition** (Settings → Motion detection, on by default): when the phone has usable Google Play services and the Physical activity permission is granted, the recorder subscribes to activity recognition (about every 30 s, keeping only the most likely type). If results cover more than half of a trip, it is classified by them, with "on foot" split into walking or running by speed; walking or cycling at car speed still counts as a vehicle. This separates fast running from slow cycling and traffic jams from cycling. It can't tell bus, subway and car apart; they are all "in a vehicle". Without Google Play services, permission, or with the switch off, the speed rules above are used. If no result arrives for 3 minutes while moving, the recorder subscribes again (after the phone was still with the screen off, Google Play services may be slow to resume). It relies on motion sensors and doesn't turn on GPS.
- **Unrecorded trips**: where two points are further apart in time than the gap threshold (subway, tunnel), a grey dashed line shows the straight-line distance, which doesn't count toward the day's distance.
- **Current location**: a blue dot, accuracy circle and heading beam as in Google Maps. While the map is visible (app in the foreground, on the Timeline page), a separate once-per-second GPS request keeps the dot live; it is removed as soon as you leave the map, go to the background or lock the screen. These fixes only move the dot: they are not saved as track points and don't affect the recorder's rounds. The system also passes them to Google Play services, so Timeline only gets more route points while you look at the map. Indoors without satellites the recorder's latest fix is used, turning grey after 2 minutes. The heading comes from the compass (rotation vector sensor, corrected to true north).
- **Map**: AMap 3D map SDK. Track points are WGS-84 and are converted to GCJ-02 inside mainland China (not Hong Kong, Macao or Taiwan) before drawing, with the same rules as the Maps offset correction. The first time, a privacy notice is shown and the SDK is only initialized after you agree; without consent the timeline and movement chart still work, and "Show map" on the map area asks again. Loading base maps needs the network, so the module app now requests `INTERNET` and related permissions; track points are drawn locally and the module doesn't upload them.
- Only the `arm64-v8a` map native library is bundled (32-bit would add about 13 MB); on other ABIs only the map is unavailable.

**Why the interval floor is 15 s**: not a system limit (the system allows one
fix per second). Timeline's GMS client sets `minUpdateInterval=15s`, so denser
fixes don't reach it.

**Why Timeline's routes are still coarse**: when GMS builds a route on the
device it drops points. Its database keeps at most one point per minute, and
neighboring points are usually more than 200 m apart, so curves get cut
straight. That is Timeline's own processing; for a detailed track use this
app's Tracks tab or export GPX.

**Checking that it works**: the Status tab shows the state, latest fix,
satellites, round results and how long GPS was on. Statistics are kept in
memory and reset when the recording service restarts. The recording service
logs one line per round to logcat (no coordinates, no root needed):

```bash
adb logcat -s TimelinePlus
```

In `adb shell dumpsys activity service com.google.android.gms/com.google.android.location.internal.GoogleLocationManagerService`
the `delivered locations` lines for `current_semantic_location` should keep
growing while you move.

## Build

Requires JDK 17 and the Android SDK.

```bash
export JAVA_HOME=$(/usr/libexec/java_home -v 17)   # macOS
./gradlew :xposed:testDebugUnitTest :xposed:lintDebug :xposed:assembleDebug
```

**Release signing**: run `scripts/setup-release-signing.sh` once to create the
key and `release-signing/release.env` (add `--github owner/repo` to also set the
GitHub Actions secrets). Then:

```bash
source release-signing/release.env
./gradlew :xposed:assembleRelease   # xposed/build/outputs/apk/release/TimelinePlus-v<version>-release.apk
```

`release-signing/` is git-ignored. Back it up: without the key you can't ship
updates to released versions.

**Versioning**: `versionName` is `timelineplus.version` from
`gradle.properties`, or the tag name when CI builds a `v*` tag; `versionCode`
is the commit count. Pushing a `v*` tag makes CI build a signed APK and publish
a release.

**AMap key**: the key is bound on the AMap open platform to the package `io.github.markjoker.timelineplus` and the SHA1 of the signing certificates (release and debug), and is not committed. Locally, put it in `local.properties`:

```properties
amap.apiKey=your key
```

CI reads the repository secret `AMAP_API_KEY`. Without a key the build still works; the Tracks tab just says no key is configured and shows no map.

**Dependency verification**: versions are locked in `xposed/gradle.lockfile`
and checksums are in `gradle/verification-metadata.xml`. After upgrading:

```bash
./gradlew :xposed:dependencies --write-locks
./gradlew --write-verification-metadata sha256 :xposed:assembleRelease :xposed:lintDebug :xposed:testDebugUnitTest
```

## Code layout

Java sources live under `xposed/src/main/java/io/github/markjoker/timelineplus/`,
split by feature; unit tests are in the matching packages under `src/test`.

| Package | Contents |
| :--- | :--- |
| root | `MainHook` (entry point, dispatches by package and process), `ModuleSettings` (keys of the Maps settings shared by the settings page and hooks) |
| `telephony` | Carrier spoofing: `CarrierSpoofHook`, `CarrierProfile` |
| `coord` | GCJ-02 offset: `Gcj02Hook`, `Gcj02`, `ExcludedRegions`, `ShiftMemo` |
| `timelineentry` | Timeline entry and signature matching: `TimelineEntryHook`, `TimelineEntryTarget`, `SignatureTable`, `SignatureMatch`, `MapsInspector` |
| `recorder` | Track recording (no Xposed): `RecorderService` (foreground service and notification), `Recorder` (round scheduling), `RecorderControl` (starts the service, checks permissions), `RecorderBootReceiver`, `RecorderPrefs`, `GpsSettings`, `FixPolicy`, `MotionGate`, `DistanceMeter`, `TrackFilter` (track point filter), `GpsTrackingPolicy`, `GpsStatusContract` |
| `history` | Movement history: `HistoryDb`, `HistoryContract` |
| `track` | Tracks (plain Java): `TrackPoint`, `TrackSegments` (segment and distance rules), `DayTimeline` (stays and trips), `GpxWriter`, `GpxReader`, `TrackFiles` (GPX / zip), `Geo` |
| `ui` | Settings page: `MainActivity` and the tab fragments (`TrackFragment`, `OverviewFragment`, `GpsSettingsFragment`, `MoreFragment`), the AMap wrapper `TrackMap`, the `DailyMovementChart` view, `ModuleApp`, `GpsStatusClient`, `LauncherIcon` and helpers |

## Troubleshooting

Hook logs don't go to logcat; the framework writes them to
`/data/adb/lspd/log/modules_*.log` (root required), also visible on the logs
page of the LSPosed manager. Track recording logs to logcat
(`adb logcat -s TimelinePlus`).

1. Check that the module is enabled with the three Google apps in scope, and
   that you rebooted afterwards.
2. Every process logs `package ready: ...` and
   `carrier spoof: N method(s) return 310030 / us`. If not, the module isn't
   loaded.
3. In the main Maps process, the forced entry logs
   `force timeline entry: installed N getter hook(s) for ...` when on and
   `force timeline entry: disabled, skip` when off. On
   `no matching signature`, extract a signature as described above.
4. The recording service logs `recorder: ready (...)` and
   `recorder: started (...)` to logcat, then one `recorder: cycle N ...` line
   per round. If Status says the recording service isn't running, check
   "Settings → Background"; on Xiaomi phones also allow Autostart.

## Contact

Questions or suggestions: Telegram [@Jax65535](https://t.me/Jax65535).

## License

[MIT](LICENSE). Licenses of bundled third-party data and icons are listed in
[NOTICE](NOTICE).
