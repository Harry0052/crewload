# Architecture

```mermaid
flowchart LR
    B[BLS published durations] --> J[Java authored interval ledger]
    J --> V[Validate and clip]
    V --> E[Minute totals and coverage]
    E --> P[Static plans JSON]
    E --> S[Indexed SQLite cross-check]
    N[NICC annual figures] --> F[PDF extraction and checksums]
    F --> O[Observed figures JSON]
    P --> H[Accessible comparison and CSV]
    O --> G[Separate observed counts panel]
```

```mermaid
erDiagram
    SCENARIO ||--o{ INTERVAL : contains
    CREW ||--o{ INTERVAL : has
    ASSIGNMENT o|--o{ INTERVAL : relates
```

Records are keyed by scenario and immutable record ID. Crew and assignment identifiers are separate tables. Intervals are positive half-open minute ranges; travel is a subset of duty, and gaps cannot become off-duty. Java validates same-crew overlaps before export; the SQL migration checks classes, keys and positive bounds. `duty-islands.sql` uses a clipped CTE, `lag` and a running sum to identify continuous islands. `EXPLAIN QUERY PLAN` verifies the index directly searches a chosen scenario and crew with start-minute bounds, rather than scanning every interval. The fixture is too small to claim a latency speedup.
