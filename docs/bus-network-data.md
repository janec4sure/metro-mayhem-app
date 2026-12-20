# London bus graph

The bundled graph is derived from [TfL iBus static data](https://tfl.gov.uk/info-for/open-data-users/our-open-data), base version **20261205**. The [iBus specification](https://ibus.data.tfl.gov.uk/ibus-static-data-documentation.pdf) describes the XML entities. TfL hosts the ZIP files in its public `ibus.data.tfl.gov.uk` S3 bucket in eu-west-1. TfL data is subject to its [Transport Data Service terms](https://tfl.gov.uk/corporate/terms-and-conditions/transport-data-service).

The importer joins productive patterns, stop coordinates and scheduled drive times from a single base version. Each edge is directed and carries its original iBus pattern identifier and the median scheduled driving seconds across all included trips. Duplicate coordinates are merged. The snapshot contains 19,896 coordinate pairs, 108,345 scheduled edges and 2,700 patterns. All bundled edges have scheduled times; no fallback times are generated. Two edges share a coordinate/pattern pair because iBus has distinct stop records at the same position.

The graph is intended for search prioritisation. It omits schedules by day/time, dwell and waiting times, disruptions and pedestrian paths. It can therefore suggest a connection that is unavailable at the intended time. The app still checks journeys with TfL. Coordinates are rounded to five decimal places and filtered to 50.8–52.2 latitude and −1.0–0.7 longitude.

## Regenerating

Use Python 3 and a new temporary input directory. Downloads include the large schedule archives, approximately 129 MB compressed for the bundled version.

```sh
python3 tools/import-tfl-bus.py --version 20261205 --input /tmp/ibus-20261205 \
  --download --output src/commonMain/kotlin/app/metromayhem/BusGraphData.kt
```

The generated Kotlin object stores newline-delimited chunks of `latE5,lonE5` stops and `fromIndex,toIndex,seconds,patternId` edges. Stop indices are zero-based across chunks. A newer base version may have different coverage and identifiers. Refresh all input files together, check counts, and rebuild the app.

The [TfL Unified API](https://tops.tfl.gov.uk/swagger/ui/index.html) also exposes route sequences, and [DfT bus open data](https://www.gov.uk/guidance/find-and-use-bus-open-data) offers another bulk source.

## Search integration

The planner computes directed shortest paths using the scheduled segment times.
It allows up to 650 m of access or egress walking and 180 m between stops,
using the configured walking speed and a 25% distance allowance. Boarding a
new pattern adds a fixed five-minute wait. Search results are capped at 90
minutes and cached for the current checkpoint set and walking speed. The
bus, rail and walking estimates guide which TfL requests to make. TfL supplies
the journey estimates used by the final solver.

## Multimodal search

The local search also traverses rail links and walking transfers between bus
and rail stops within 400 m. Boarding adds five minutes for a bus pattern or
three minutes for rail. Rail links aggregate lines at stations, so the model
does not include line-specific interchange times. The search is capped at
90 minutes and remains a heuristic for TfL verification.
