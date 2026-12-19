# Historical London checkpoint fixtures

These are partial, manually transcribed test datasets from public Lupine Racing
replay maps. They are suitable for CSV import and planner testing. They do not
reconstruct entire races or contain entrant tracks or results.

| Edition | Public replay | Rows |
| --- | --- | ---: |
| 2 May 2026 | [Map](https://lupinetracking.azurewebsites.net/map/36ed1782-3b3a-444d-9a22-27322fb248a5/replay/entrant/4010c644-f893-4d10-958a-d12f5b6db861) | 16 |
| 18 July 2026 | [Map](https://lupinetracking.azurewebsites.net/map/0b2cf61b-4c32-44e9-a651-9863619900fd/replay/entrant/fa3fe76b-90ec-463e-8035-dcbb09fb22a7) | 16 |
| 22 August 2026 | [Map](https://lupinetracking.azurewebsites.net/map/c57ef261-6624-4f13-8d50-3edf4da70706/replay/entrant/8a7bdf0b-1635-48e7-9bfd-28d05f7cef69) | 15 |
| 19 September 2026 | [Map](https://lupinetracking.azurewebsites.net/map/0ad61a6f-5200-4a58-a4e3-d688bb1d1c7d/replay/entrant/b1b99534-65db-45ec-ac60-65ba354f4660) | 15 |
| 24 October 2026 | [Map](https://lupinetracking.azurewebsites.net/map/6c532881-6dd5-4ec3-bf6c-5c6db7c2a9cd/replay/entrant/6ea64bcd-95df-499d-aaea-907b5be02ee9) | 15 |
| 14 November 2026 | [Map](https://lupinetracking.azurewebsites.net/map/3cb8bea5-c398-41f2-b5a0-1fd7b8992a26/replay/entrant/446bebaf-1031-4bf2-8e87-683e0e3e8ddb) | 13 |

Source index: [Lupine public results](https://lupinetracking.azurewebsites.net/results/list).

Names and base points come from the public checkpoint popups. Coordinates
are approximate map-marker positions inferred from the displayed Web Mercator
map at zoom 10. They may differ from the official check-in point. Some markers
were obscured or could not be confidently identified and were omitted.
The August entry with a duplicate label was omitted. Bonus is set to zero
because the public popup does not establish the bonus available at a given
moment. Four service minutes is a test assumption, not a historical measurement.
Use the official briefing for actual race locations, bonuses and task times.

To import, open **Checkpoints → Import CSV**, select a file, validate and replace
the example list. Set a real origin, deadline and finish separately.
