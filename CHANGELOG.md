# Changelog

## 0.2.0 (2026-12-05)

- The public page now leads with the London Fire Brigade mobilisation ledger: 393,581 unique appliance mobilisations from the 4 December 2026 extract, with the return time blank on 393,580 of them.
- Author-defined schedules moved to `data/fixtures.json` and are labelled as a test fixture.
- Java reconciles the published second counts. SQLite repeats the sums. The docs record the hash, the row counts and the zero-mismatch result.
- The Pages workflow builds `web/` and deploys on push to `main`.

## 0.1.0

- Exact Java minute ledger and indexed SQLite check for the fixture schedules.
- NICC annual request counts and the first static page.
