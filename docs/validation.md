# Validation

Retrieved 2026-12-04. Official file SHA-256 `d4358ab8722a993ba5d2a3d343d16093d4a2e11b281820da49c4b4f0580047c5`. Published rows **395,972**. Ledger rows **393,581**. Return time blank **393,580**.

Java recomputes every total from `data/lfb-slim.csv.gz` and checks it against `data/lfb-source.properties`. SQLite recomputes the same totals from the gzip with a separate query. `make test` fails if the three disagree.

## Measured results

| Check | Result |
| --- | --- |
| Published data rows | 395,972 |
| Unique mobilisation ids kept | 393,581 |
| Extra copies removed | 2,391 |
| Duplicate id groups | 1,576 (1,549 exact, 27 borough or ward only) |
| Return time recorded | 1 (mobilisation 7195812) |
| Return time blank | 393,580 |
| Rows with turnout, travel and attendance | 391,769 |
| Rows missing turnout or travel | 1,812 |
| Turnout + travel ≠ attendance | 0 |
| Turnout seconds | 30,044,486 |
| Travel seconds | 117,440,213 |
| Attendance seconds on complete rows | 147,484,699 |
| Attendance seconds on every kept row | 147,682,005 |
| Travel share of complete attendance | 117,440,213 / 147,484,699 = 79.6% |
| Home-station rows | 379,188 |
| Other-station rows | 13,861 |
| Location unrecorded | 532 |
| Distinct mobilisation days | 668, with no calendar gap from 2025-01-01 through 2026-10-30 |
| Maximum \|minute-clock arrival − attendance seconds\| | 59 seconds, on a check of every kept row |
| Rows with that difference ≥ 60 seconds | 0 |
| Performance flag versus pump order exceptions | 0 |
| Minute-clock scene rows | 393,373, summing to 415,021,680 seconds |
| Scene time unrecorded | 208 |
| Scene-sum error bound | 23,209,007 seconds (59 seconds × 393,373 rows) |
| Highest published attendance | 1,200 seconds, and 9 rows sit on that value |
| Home-station label disagreement | A371: Barnet 1,877 rows, Watford 1 row |

30,044,486 + 117,440,213 = 147,484,699. That identity is the reconciliation. Travel is 32,622 hours 16 minutes 53 seconds. Turnout is 8,345 hours 41 minutes 26 seconds.

## What the checks are

The second fields are the exact published durations. On every complete row, turnout seconds plus travel seconds equals attendance seconds. The clock columns are published at minute resolution: every arrival clock is a multiple of 60 seconds, and it lands within 59 seconds of the attendance field. That is a measured difference between two published representations of the same interval, not a model error.

Performance reporting value `1` matches pump order 1, value `2` matches pump order 2, and `Not Used` matches pump order 3 or higher. The kept extract has zero exceptions.

Home station in the table is the modal station among rows already marked `Home Station`. One appliance disagrees with itself: A371 has 1,877 home-station rows at Barnet and 1 at Watford. The page says so.

The one populated return is mobilisation **7195812**, incident 243715-30122025, appliance F261, home station Bethnal Green, mobilised 2025-12-30 20:54:00, attendance 97 seconds. Turnout and travel are blank on that row, and the deployed-from station is blank. It is included in the mobilisation count and excluded from the travel share.

## What is not claimed

Scene time is the difference of two minute clocks. Each recorded scene interval can miss the true duration by up to 59 seconds, so the summed scene clock of 415,021,680 seconds carries a bound of 23,209,007 seconds. The headline does not use it.

Nine rows are published at exactly 1,200 attendance seconds and none are higher. The tail declines through the previous minute and then stops on that round number. That pattern can be a ceiling in the published field. It is not reported as a proven maximum time on the road.

A blank return is an unrecorded available-again time. The ledger does not fill it with rest, off-duty, or readiness. Sums are sums of mobilisation records. They are not a union of a shift, and overlapping minute clocks are not subtracted, because the headline uses the published second fields rather than a clock union.

NICC’s 3,350 and 2,126 crew requests reconcile to filled + canceled + unable to fill inside each year’s PDF. They are census counts of requests for those two reporting years, not a sample and not a London duty total. No confidence interval is claimed.

The author-defined fixture checks overlap rejection, clipping, unknown gaps, and continuity of the interval engine. Its BLS duration anchors match the template by construction, so the template discrepancy is zero minutes. That does not validate the London file. There is no fatigue, sleep, or staffing model in either path.

## Reproduce

```bash
python3 scripts/fetch_data.py --only lfb
java src/CrewLoad.java --observed data/lfb-slim.csv.gz data/lfb-source.properties web/ledger.json
make test
```

`make test` rebuilds both JSON files and fails if `web/ledger.json` or `data/fixtures.json` drifts from the generators.
