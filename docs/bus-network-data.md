# London bus data sources

TfL's [open data portal](https://tfl.gov.uk/info-for/open-data-users/our-open-data) lists the iBus static feed. The [iBus specification](https://ibus.data.tfl.gov.uk/ibus-static-data-documentation.pdf) describes stop coordinates, directed patterns, scheduled drive and wait times, calendars and geometry. The feed is large, so a future importer should aggregate segment times by route and time of day offline and bundle a compact graph. Check the feed access terms and registration requirements before importing.

The [TfL Unified API](https://tops.tfl.gov.uk/swagger/ui/index.html) also exposes route sequences, but collecting all routes requires many requests. The [Department for Transport bus open data guidance](https://www.gov.uk/guidance/find-and-use-bus-open-data) describes an alternative bulk feed. Verify London coverage before relying on it.

No bus graph has been imported yet. Live TfL journey requests already include buses.
