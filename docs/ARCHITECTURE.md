# Architecture

```mermaid
flowchart LR
  A[LFB mobilisation CSV] --> B[Dedupe and slim extract]
  B --> C[Java second ledger]
  B --> D[SQLite sums]
  C --> E[ledger.json]
  D --> C
  F[NICC annual PDFs] --> G[nicc.json]
  E --> H[Static page]
  G --> H
  I[Labelled test fixture] --> J[Java interval tests]
```

The page is static. `web/ledger.json` is the observed appliance ledger. `web/nicc.json` is the separate U.S. request series. Relative URLs keep both working at the site root and at `/crewload/`.

Java is the ledger. It reads the gzipped extract, rejects a duplicate mobilisation id, a non-minute clock, or a properties file that disagrees with the bytes, and writes the JSON. SQLite repeats the sums, the maximum attendance, the day span, and the pump-order identity. The interval engine still evaluates the labelled fixture: half-open minute spans, travel counted inside duty, gaps left unknown, overlaps rejected. `data/duty-islands.sql` uses a clipped CTE and a running sum for that fixture only. `EXPLAIN QUERY PLAN` checks that the composite index seeks a scenario and crew. The fixture is too small to claim a speedup, and its rows are not observations.

```mermaid
erDiagram
  MOBILISATION {
    text id
    text appliance
    text station
    int attendance_s
    int travel_s
    int turnout_s
  }
  APPLIANCE ||--o{ MOBILISATION : records
```
