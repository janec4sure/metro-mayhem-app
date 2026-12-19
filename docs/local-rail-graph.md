# Local rail graph

The planner uses a bundled, approximate graph to rank connections for TfL verification. It covers Tube, DLR, Elizabeth line, Overground and tram connections where present in the source. Unmatched station IDs fall back to the existing origin-time heuristic. It does not supply turn-by-turn instructions or establish a journey's availability.

The connection data is adapted from Johannes Schrott, [London Public Transport (2026)](https://doi.org/10.5281/zenodo.18479732), [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/), via the [Neo4j source repository](https://github.com/neo4j-partners/neo4j-transport-for-london). Station identifiers were matched by name and proximity using [London Underground station data](https://github.com/MSH-01/london-underground). The generated graph aggregates lines at stations, omits unmatched IDs, and assigns approximate edge costs from distance. It does not model schedules, transfer times, disruptions or directional restrictions. TfL verification remains required.

The bundled graph can be inspected in `LondonRailGraph.kt`. Its costs are search estimates only. Refresh the source and ID mappings when network changes warrant it.

For coordinate checkpoints, search now considers mapped rail stations within
1 km of each endpoint. Walking access and egress use the configured speed and
a 25% distance allowance, with three minutes for boarding. Multiple stations
are considered. This remains an approximate search heuristic and cannot
guarantee the globally fastest itinerary within the limited TfL query budget.
