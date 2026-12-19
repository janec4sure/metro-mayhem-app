# Metro Mayhem UX assessment

## Executive summary

Metro Mayhem is a London race companion for choosing the next checkpoint under time pressure. The shared Android/iOS interface already has a coherent dark palette, visible navigation, a prominent next-stop card when data is available, and useful route detail. The largest risk is confidence during incomplete or changing plans. A racer needs to know where to go, how certain the recommendation is and how much finish time remains at a glance.

**Recommendation** — make Race a focused live decision screen, separate setup and simulation from racing, and give loading, stale and unavailable data explicit states. Preserve the existing planner and bottom navigation initially.

## Scope and evidence

Reviewed shared Compose UI in `App.kt`, `Visuals.kt`, `Csv.kt`, `Simulation.kt` and `TravelHints.kt`, the README and `tests/UX-validation.md`. Inspected existing Android screenshots in `/private/tmp/metro-*.png`, including `metro-final-race.png`, `metro-final-visual.png`, `metro-checkpoints-visual.png`, `metro-import-v2.png` and `metro-route-controls.png`. These are historical captures and may differ from the current uncommitted source. The validation log reports an Android emulator import and live-routing exercise. No new interactive session, iOS exercise, assistive technology test or user study was performed. Findings below are heuristic assessments and source observations, with impacts to validate in testing.

Applied [UI UX Pro Max](https://github.com/nextlevelbuilder/ui-ux-pro-max-skill) accessibility, touch, feedback, layout and navigation priorities. Ran its design-system search for transport operations dashboards and focused UX searches for validation and touch targets. The first race dashboard query returned a marketing-oriented pattern and was rejected as a poor fit. The operations result informed the restrained visual direction; its desktop sidebar and typography are adapted to native mobile use. Compose Multiplatform is the actual stack, so Android Compose guidance is a reference with iOS behaviour requiring separate verification.

## Findings

Priority reflects likely impact during a timed race and confidence in the source evidence.

| Priority | Observation and evidence | Suggested change |
|---|---|---|
| P0 | Race starts with sample data and a default five-hour deadline if no saved state exists. The example warning appears below the next-stop area and only while the list equals the demo (`App.kt:35–40,192–197`). A user could mistake a sample plan for their event. | Introduce a first-run readiness checklist for event checkpoints, deadline, origin and optional finish. Label sample data persistently and offer a clear import action. Require explicit confirmation before treating the event as ready. |
| P0 | Replanning clears results and the live snapshot immediately (`App.kt:89–104`). Slow or rate-limited TfL calls can leave the main action unavailable. Partial progress is shown in multiple places (`199–205`, `240–242`). Historical screenshots show progress and setup occupying the main view. | Retain the last plan with a prominent timestamp and stale label when inputs still match. If inputs changed, prevent using the old recommendation as current. Show the next available action, retry timing and one progress indicator. Distinguish checking, partial, ready, stale and offline states. |
| P1 | Race mixes simulation controls, origin/finish, plan summary, diagnostics, alternatives and the stop list in one scrolling column (`125–325`). The screenshot shows substantial vertical space consumed before actionable content when planning is slow. | Put time remaining, next stop and route action first. Show finish reserve and plan confidence beside the recommendation. Collapse later stops and diagnostics. Move simulation entry into Settings and keep an unmistakable simulation banner while active. |
| P1 | Route details, travel options and tight changes are nested dialogs (`App.kt:475–521`, `TravelHints.kt:71–126`). During travel, a long scrollable dialog can obscure essential steps and make back navigation cumbersome. | Use a full-screen route detail with sequential legs, departure/arrival times, disruption and tight-change warnings inline. Keep the next instruction visible; expose walking comparisons and live departures on demand. |
| P1 | Completion uses a short “Done” action and the confirmation pre-fills the available bonus (`App.kt:175–182,430–453`). The official check-in is separate and bonus availability can change. | Label the action “Record completion”, explain official check-in first, and ask for actual earned bonus explicitly. Provide an undo with the recorded score and clarify that the companion does not submit evidence. |
| P1 | Settings contains time adjustments and finish controls but the main default deadline can appear authoritative (`App.kt:364–405`). Relative time adjustments are easy to apply repeatedly. | Let users set and review the absolute London deadline, finish and reserve. Show a confirmation summary for changes during a race. Keep quick adjustments secondary. |
| P1 | Checkpoint delete occurs immediately in the edit dialog (`App.kt:598–600`); CSV replacement defaults on (`Csv.kt:74,89,128`). Completion history may be lost on replacement. | Confirm deletion and replacement with affected counts and completed status. Offer undo where practical. Preview all imported rows and show how many will be replaced before import. |
| P1 | Tab selection is conveyed through custom clickable columns (`App.kt:412–419`) without explicit selected semantics. Some checkpoint buttons use `40.dp` sizing (`352–360`); station rows use small vertical padding (`573`). | Use native navigation items with selected semantics and accessible roles. Verify actual hit areas at 48dp Android and 44pt iOS, including expanded hit bounds and spacing. Test TalkBack, VoiceOver and keyboard focus. |
| P2 | Small uppercase labels and 11–12sp captions recur throughout `App.kt` and `Visuals.kt`. Several metric captions use single-line limits (`Visuals.kt` StatTile and MiniStat). Large text may clip or crowd rows. | Increase essential secondary text to about 14–16sp, allow wrapping and adaptive rows, and test maximum text size. Use uppercase only sparingly. |
| P2 | CSV validation reports the first failure as text and resolves stations sequentially (`Csv.kt:98–124`). Loaded file editing is compact, but a three-row preview hides most changes (`93–96`). | Show row-specific errors and resolution progress, let users inspect all rows, and retain input on errors. Clearly mark ambiguous stations and offer a choice where possible. |
| P2 | Station search retains previous remote results when the query changes (`App.kt:558–573`), and the picker initially lists all bundled stations. | Clear stale results on query edits, show loading and empty states, and prioritise recent stations. Use a dedicated searchable sheet for origin and finish. |

## Proposed experience

### Race

1. Compact header with live/simulation status and time remaining. Show the finish deadline in London time on request.
2. Hero card with next checkpoint, station, travel time, task time, base points and available bonus. Include “View route” as the primary action and “Record completion” as secondary.
3. Inline route confidence and last updated time. Use text and an icon for disruptions and stale data. Show approximate finish margin with reserve included.
4. A single Replan control, with progress and retry guidance when relevant. Keep the prior plan visible only with a clear freshness status and matching inputs.
5. Collapsible upcoming stops and compare alternatives. Each alternative shows travel, task time, points and effect on finish margin before prioritisation.

### Setup and supporting screens

- **Checkpoints** — compact list with search, completion status and clear edit actions. Import opens a staged file/paste, validate, review and confirm flow. Keep example data visibly separate from event data.
- **Settings** — event deadline, origin, finish, buffer and reserve grouped under race setup. Place simulation and TfL connection in secondary sections. Explain location use and provide manual station entry.
- **Route** — full-screen ordered legs with line/mode, stop, time and actionable disruption text. Keep a clear back action and separate arrival from official completion.

### Visual direction

Retain the dark navy background and mint action accent for outdoor use, with amber for caution and coral for errors. Reserve colour for consistent meanings and pair it with text. Use a restrained hierarchy of one primary action, strong headings and flatter secondary surfaces. Adopt 4/8-unit spacing, scalable native sans-serif typography and consistent line icons. Validate contrast on actual composited surfaces, including disabled, focus and warning states. Offer a light theme only after checking outdoor readability and platform preferences.

## Delivery plan

| Stage | Work | Exit criteria |
|---|---|---|
| 1 · Readiness and trust | Add setup checklist, explicit event confirmation, plan state model, stale/partial/offline messaging and safe retry. | No example plan appears ready without confirmation. Failed or slow refreshes show a clear state and do not silently present mismatched routes. |
| 2 · Race screen | Reorder content around next stop, route and finish margin. Move simulation setup to Settings; collapse diagnostics and later stops. | On a small phone, a ready recommendation and primary action are visible without scrolling. No-ready state presents a useful next action. |
| 3 · Route and data flows | Replace route dialog with a full-screen detail, clarify completion and bonus entry, add confirmation/undo for destructive changes, improve CSV review and search. | Users can review all import rows, recover from mistakes and distinguish official check-in from local recording. |
| 4 · Accessibility and polish | Adopt semantic navigation and controls, verify touch targets, scalable text, contrast, safe areas and reduced motion. Test Android and iOS in portrait and landscape. | TalkBack and VoiceOver traverse in reading order and announce state. Largest text sizes have no clipped essential information. |
| 5 · Validate | Run moderated tests with novice and experienced racers, using a simulated disruption and network failure. Compare against the current build. | Track time to identify next stop, correct finish-margin interpretation, import success, completion errors and recovery time. Set targets from baseline results. |

## Verification checklist

Test first launch, sample replacement, invalid CSV, ambiguous station, denied GPS, changed deadline, slow/failed TfL, rate limiting, app background/resume, simulation exit and completion undo. Exercise 16 checkpoints and long names with large text. Verify both platforms on small and large screens with screen readers. Recheck screenshot evidence against the current build before estimating implementation effort.
