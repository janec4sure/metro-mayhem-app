# UX validation

Android emulator, 1080 × 2400, December 2026

- Opened Checkpoints, selected the November CSV through the system file picker,
  validated all 13 rows and imported the list.
- Returned to Race and observed a live TfL recommendation, a disruption warning,
  journey legs and times. Opened the finish chooser and selected Waterloo.
- The original file-loaded dialog expanded the entire CSV and hid the action.
  The revised dialog shows a compact file summary and a three-row preview.
  Repeated file selection and validation with the revised dialog successfully.
- The finish is now visible on Race, with station, GPS and coordinate entry.
  Completing a checkpoint now asks for the bonus actually earned.
- Nearby onward routes are checked across checkpoints early in planning.
  Recommendations remain provisional until sufficient routes have been checked.

## Limits

TfL access is network dependent and anonymous requests are rate limited. A full
16-stop matrix may take minutes. The emulator exercised live routing on the
previous route-check ordering, and the revised ordering was build-tested.
Historical pins are approximate. Check the official briefing before racing.
The iOS UI was not manually exercised in this validation.
