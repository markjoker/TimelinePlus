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
- **GPS for Timeline** (optional): requests GPS in rounds inside Google Play
  services so Timeline gets satellite fixes and records fuller routes, like
  keeping GPSLogger running in the background.

## Track features moved to StepTrace

This project is back to being just an Xposed module: it unlocks Timeline, shows
its entry, fixes the map offset and feeds Timeline with GPS fixes.

Track recording, the track map, the daily movement chart, GPX import/export and
activity recognition, which were added in development builds, have been removed.
Track and workout recording continues in the author's new app, **StepTrace
(步迹)**. It is a standalone app for phones and car head units and needs neither
root nor Xposed. The two apps can be used side by side.

- v1.0 never had these features, so upgrading from it changes nothing here.
- If you used a development build with tracks, save them **before** upgrading
  with "Settings → Track recording → Export tracks", then import the GPX file
  into StepTrace. The new version has no export.
- To try StepTrace, contact the author on Telegram:
  [@Jax65535](https://t.me/Jax65535).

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
A bottom navigation bar has three tabs:

| Tab | Contents |
| :--- | :--- |
| Status | Whether the module is active, state, latest fix, session statistics and environment of GPS for Timeline; read-only |
| Settings | Force Timeline entry, the GPS for Timeline switch and options |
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

**What it does**: the GMS fused location provider passively receives every GPS
fix on the system and forwards it to Timeline's client
`current_semantic_location`. The module requests `GPS_PROVIDER` updates **in
rounds** inside the GMS main process: turn GPS on, turn it off once there is
an accurate satellite fix, the accuracy retry time runs out or the round times
out, then wait one interval, woken by `AlarmManager`.

- **GPS only**: no fused, Wi-Fi or cell positioning.
- Requests are made as GMS, which holds system-granted fine and background
  location, is on the battery-optimization allowlist and is bound by system
  services, so it outranks apps that rely on a foreground-service notification.
  No notification is needed and the module app needs no permissions. If GMS is
  killed, the system restarts it right away and tracking continues.
- Runs only in the primary user's `com.google.android.gms` main process.
- When off, no location is requested. Changes apply immediately. After first
  installing or updating the module, reboot or force-stop Google Play services.

**Options** ("Settings" tab):

| Option | Default | Meaning |
| :--- | :--- | :--- |
| Interval | 30 s | Wait after a round before the next, 15–3600 s |
| Keep GPS on | off | Keep the request between fixes; accuracy and timeout unused |
| Required accuracy | 40 m | End the round on a satellite fix at least this accurate; 0 ends on the first satellite fix |
| Accuracy retry time | 15 s | After the first position (including the system-assisted one), how long to wait for an accurate satellite fix; 0 ends on the assisted position |
| Round timeout | 60 s | Give up the round after this long; 0 = no limit |
| Only when moving | on | Pause GPS when the significant motion sensor didn't fire for two rounds in a row; resume as soon as it does (one missed round, as when walking slowly or waiting at a light, doesn't interrupt). Devices without the sensor keep tracking normally |
| Heartbeat while still | 0 (off) | Take a fix this often anyway while still |

There is also a shortcut to system location settings and "Reset to defaults".

**System-assisted position**: when the Xiaomi location layer receives a GPS
request, it first reports its network location (Wi-Fi and cell data for China)
as a gps fix, about ±30 m, before the satellites are working. GMS still
receives it and passes it to Timeline, but it must not end the round or the
satellites would never be used. It only counts as the first position; the round
then waits up to the accuracy retry time for a satellite fix and otherwise ends
as "system-assisted". Outdoors the first satellite fix took a median of 3 s
(9 s at the 90th percentile); indoors GPS stays on about 15 s per round.

**Why the interval floor is 15 s**: not a system limit (the system allows one
fix per second). Timeline's GMS client sets `minUpdateInterval=15s`, so denser
fixes don't reach it.

**Why Timeline routes still aren't very detailed**: when GMS computes routes on
the device it drops some of the points. Its Timeline database keeps at most one
point per minute, usually 200 m or more apart, so curves get cut. That is
Timeline's own processing and the module can't change it; for detailed tracks
use a dedicated track recorder.

**Checking that it works**: the Status tab shows the state, latest fix,
satellites, round results and how long GPS was on. The data comes from the GMS
process and is kept in memory only. The module log has one line per round
(no coordinates):

```bash
adb shell su -c 'grep -a "gps tracking" $(ls -t /data/adb/lspd/log/modules_*.log | head -1) | tail -20'
```

In `adb shell dumpsys activity service com.google.android.gms/com.google.android.location.internal.GoogleLocationManagerService`
the locations delivered to `current_semantic_location` (`delivered locations`)
should keep growing while you move.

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
| root | `MainHook` (entry point, dispatches by package and process), `ModuleSettings` (setting keys shared by the settings page and hooks) |
| `telephony` | Carrier spoofing: `CarrierSpoofHook`, `CarrierProfile` |
| `coord` | GCJ-02 offset: `Gcj02Hook`, `Gcj02`, `ExcludedRegions`, `ShiftMemo` |
| `timelineentry` | Timeline entry and signature matching: `TimelineEntryHook`, `TimelineEntryTarget`, `SignatureTable`, `SignatureMatch`, `MapsInspector` |
| `gps` | GPS for Timeline: `GpsTracker` (GMS process), `GpsSettings`, `FixPolicy`, `MotionGate`, `DistanceMeter`, `GpsTrackingPolicy`, `GpsStatusContract` |
| `ui` | Settings page: `MainActivity` and the tab fragments, `ModuleApp`, `GpsStatusClient`, `LauncherIcon` and helpers |

## Troubleshooting

Module logs don't go to logcat; the framework writes them to
`/data/adb/lspd/log/modules_*.log` (root required), also visible on the logs
page of the LSPosed manager.

1. Check that the module is enabled with the three Google apps in scope, and
   that you rebooted afterwards.
2. Every process logs `package ready: ...` and
   `carrier spoof: N method(s) return 310030 / us`. If not, the module isn't
   loaded.
3. In the main Maps process, the forced entry logs
   `force timeline entry: installed N getter hook(s) for ...` when on and
   `force timeline entry: disabled, skip` when off. On
   `no matching signature`, extract a signature as described above.
4. The GMS main process logs `gps tracking: ready (...)` at start, then
   `gps tracking: started (...)` and one `cycle N ...` line per round when GPS
   for Timeline is on. If Status says Google Play services hasn't loaded the
   new module, reboot.

## Contact

Questions or suggestions: Telegram [@Jax65535](https://t.me/Jax65535).

## License

[MIT](LICENSE). Licenses of bundled third-party data and icons are listed in
[NOTICE](NOTICE).
