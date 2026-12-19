# Metro Mayhem Race Companion

An independent London race-planning companion for Lupine Racing's Metro Mayhem format. Shared Kotlin Multiplatform and Compose Multiplatform code powers Android and iOS.

## Race day

1. Set the official London finish date and time from the **Race** screen or **Settings**. Enter it as `YYYY-MM-DD HH:mm:ss` (seconds optional). The app counts down to that fixed deadline. Choose an optional finish station and set the journey buffer and finish reserve in **Settings**.
2. Open **Checkpoints → Import CSV**. Choose a file or paste data, validate the preview, then import. Replacing the example list is the default.
3. Choose your starting station or enable foreground GPS from **Race → Change**.
4. Follow the next checkpoint and open **View route** for leg instructions and times. Mark a task done after checking in with the official Lupine tracker.
5. Use **Disruption? Replan** to discard cached routes and check again. Compare reachable alternatives and prioritise one if you need to override the plan.

The example checkpoints are fictional. The companion does not submit evidence, check in with Lupine, or access a private Lupine account. No documented public checkpoint API was found during research. Use the official event materials and tracker for authoritative rules, points and validation.

### CSV format

See [examples/checkpoints.csv](examples/checkpoints.csv) and the [six historical London fixtures](tests/fixtures/historical/README.md). Historical coordinates are approximate and task times are assumed.

```csv
name,station,points,bonus,service_minutes
Example clock,Bank,45,10,4
Example location,"51.513093,-0.124436",30,0,5
```

Required columns are `name`, `station` and `points`. Optional `bonus` defaults to 0 and `service_minutes` to 4. The station may be a TfL stop ID, station name or quoted latitude/longitude. Ambiguous station searches require a specific stop ID. Up to 16 checkpoints can be imported. Enter the currently available bonus and update it if another team claims it. Completion and scores are recorded locally.

### Simulation

Choose **Race → Simulation**, enter a London local date and time and the
remaining race minutes, then select **Set clock**. The +5m, +15m and +60m
controls advance the clock. Open a route and choose **Simulate arrival** to
advance by travel time and buffer. **Simulate** on the next checkpoint advances
by travel, buffer and task time and records its completion in the session.
Choose **Live** to restore the original race state. Simulation changes are
discarded on exit or app restart.

Simulation requests TfL journeys for the chosen departure time. The initial
travel checks use that same departure time for each selected pair, and up to three onward legs
are checked at their predicted times. Results depend on TfL timetable coverage.
Past dates do not provide archived live conditions. London daylight-saving
transitions can make a local time ambiguous or nonexistent.

The unavailable-estimates panel separates rate limits, missing journeys, invalid
requests, timeouts, network errors and TfL service errors. Overnight service
gaps can cause missing journeys. A rate limit pauses further requests and leaves
a partial plan. Planning automatically retries after the cooldown, reusing
successful estimates for up to ten minutes, provided their departure has not
passed. Origin estimates expire after one minute or at departure expiry,
whichever comes first. Simulation compares against the selected simulated time. Replan also reuses valid estimates and respects the cooldown.

### Planning and limitations

The planner maximises base points plus entered bonuses subject to the remaining time, task durations, per-journey buffers and an optional finish reserve. Subset dynamic programming finds the best sequence for the available directed travel-time snapshot. It retains the earliest arrival for each visited subset and last checkpoint. Missing edges are treated as unavailable. Routes are checked progressively, so early plans are provisional.

Origin journeys are checked first. Inter-station estimates are cached for up to ten minutes, and the next three onward legs are checked at predicted departure times after the snapshot is built. Slower forecasts trigger another search. Future services, disruptions, walking and task duration remain uncertain. This is a practical estimate, not a guarantee of an optimal time-dependent route. Replan after a disruption or changed bonus. GPS updates are foreground only and require permission.

Anonymous TfL access is limited. The app throttles requests and progressively fills the matrix. For 16 stops, the planner checks up to 48 directed checkpoint connections instead of all 240. It first checks origin and optional finish journeys, then uses a beam search to select promising missing connections in batches of 12. The final plan uses verified connections only. This can miss a better route through an unchecked connection. Walking comparisons and departure forecasts can add requests. An optional TfL subscription key in Settings permits faster requests. In Settings, choose **Subscription key** (`subscription-key`, default), **App key** (`app_key`), or **Automatic**. Automatic tries the subscription parameter and falls back to `app_key` when TfL explicitly rejects the key. Use **Check TfL connection** to see which parameter TfL accepts. An optional authorised backup key is tried after primary rejection, service failure or rate limiting. Each key follows its own retry delay; when both are limited the app waits for the first available key. The primary is tried again after its rate-limit cooldown. Settings shows successful requests, limits and other errors over 1 minute, 15 minutes or the current connection session, plus recent switches. The backup stays active until it fails or you select **Prefer primary again**. Changing key settings resets the session statistics. This does not verify the subscription quota. Rejected keys are shown separately from rate limits. The key is stored in local app preferences and sent to TfL; use a suitably scoped key. Obtain one from the [TfL API portal](https://api-portal.tfl.gov.uk/products).

### Fast connections

Travel options highlights tight changes with up to two minutes of estimated spare time and lets you check live arrivals at the next stop. Allow time for platforms, gates, accessibility and missed services. A short gap is never guaranteed.

The app suggests nearby station pairs for street-level comparisons. It requests TfL walking and transit estimates for the selected detour, including onward departure times, and lets you prefer a faster estimate for two minutes. Direct journeys between curated pairs are also checked for a faster walk. Street access and fares can differ. TfL's official out-of-station interchange rules determine permitted interchange times.

## Build

Requirements include JDK 17, Android SDK 36 and Xcode for iOS.

```sh
./gradlew assembleDebug
```

The APK is written to `build/outputs/apk/debug/MetroMayhem-debug.apk`.

Open `iosApp/MetroMayhem.xcodeproj` in Xcode and run the MetroMayhem scheme. The build phase invokes Gradle to build the shared framework. Configure your signing team for a physical iOS device.

### Tests

```sh
./tools/test-planner.sh
```

The seeded tests compare the planner against a separate brute-force oracle on 3,000 small snapshots, including closures, delays, finish constraints and buffers. A 16-stop run measures search time. A separate 250-race simulation compares replanning against a points-per-minute greedy policy after a disruption. Results depend on the synthetic scenarios and do not establish real-world race performance.

## Sources

- [Lupine Racing London Metro Mayhem](https://lupinetracking.azurewebsites.net/entry-forms/metro-mayhem-ldn/0ad61a6f-5200-4a58-a4e3-d688bb1d1c7d) describes weighted checkpoints, first-visitor bonuses and TfL-only travel for that edition.
- [Lupine Racing formats](https://www.lupine.co.uk/race/race-formats.html) and [tracker guide](https://www.lupine.co.uk/race/app-guide.html).
- [TfL Unified API](https://push-api.tfl.gov.uk/) and [API products](https://api-portal.tfl.gov.uk/products).
- [TfL walking map](https://tfl.gov.uk/cdn/static/cms/documents/walking-tube-map-zones-1-3.pdf) and [out-of-station interchanges](https://tfl.gov.uk/corporate/publications-and-reports/out-of-station-interchanges).

Powered by the Transport for London Journey Planner API. This app is independent of TfL and Lupine Racing.

### Android preview releases

Run `./gradlew assembleRelease` for the smaller, minified preview APK in
`build/outputs/apk/release/`. Run `./gradlew assembleDebug` for the debug APK.
Both preview variants use the same debug signing configuration for in-place
updates. Production distribution would require a private release signing key.
