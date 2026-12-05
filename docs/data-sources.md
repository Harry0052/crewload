# Data sources

## London Fire Brigade mobilisation records

Observed appliance ledger.

- **Publisher:** London Fire Brigade, via the [London Datastore](https://data.london.gov.uk/dataset/london-fire-brigade-mobilisation-records-24r65).
- **File:** [LFB Mobilisation data from 2025 onwards](https://data.london.gov.uk/download/24r65/7d5b4e2f-3ddb-48b9-8a4d-bf86bdf6a4ef/LFB%20Mobilisation%20data%20from%202025.csv). The dataset page states the licence as Open Government Licence v2.0, and the page’s JSON-LD `license` field is `https://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/`.
- **Licence:** [Open Government Licence v2.0](https://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/). Contains public sector information licensed under the Open Government Licence v2.0. London Fire Brigade publishes the file and does not endorse this project.
- **Retrieved:** 2026-12-04.
- **SHA-256:** `d4358ab8722a993ba5d2a3d343d16093d4a2e11b281820da49c4b4f0580047c5`.
- **Size:** 86,883,094 bytes.
- **Published data rows:** 395,972, excluding the header. Mobilisation timestamps run from 2025-01-01 00:02:00 through 2026-10-30 23:54:00, 668 continuous calendar days.
- **Rows in the ledger:** 393,581 unique `ResourceMobilisationId` values. 2,391 extra copies were removed: 1,549 groups were exact duplicate rows, and 27 groups differed only in borough or ward. The build refuses a duplicate id that differs in any other field. The kept row is the first copy in the file.
- **What the extract keeps:** mobilisation time, incident number, mobilisation id, appliance code, station name, home/other/unknown deployment location, pump order, performance flag, turnout seconds, travel seconds, attendance seconds, whether a return time is present, the minute-clock arrival interval, and the minute-clock scene interval.
- **What it leaves out:** borough, ward, delay codes, and any narrative. The public file does not name firefighters. Appliance codes and station names are operational labels from that file.

`make data` (or `python3 scripts/fetch_data.py --only lfb`) re-downloads the CSV, writes `data/lfb-slim.csv.gz` and `data/lfb-source.properties`, and prints the new hash. Java then rebuilds `web/ledger.json`.

## NICC crew requests

Separate national series, not used in the appliance arithmetic.

- **Publisher:** National Interagency Coordination Center, printed in the NIFC annual reports.
- **2024:** [annual report, printed page 23](https://www.nifc.gov/sites/default/files/NICC/2-Predictive%20Services/Intelligence/Annual%20Reports/2024/annual_report_2024.pdf#page=27). 3,350 crew requests, of which 1,839 were filled, 636 were canceled and 875 were unable to fill. PDF SHA-256 `3d046201bbcfdec56b1b919216b5ddfbb8125a426b223989c22ac7c104238c0f`.
- **2025:** [annual report, printed page 25](https://www.nifc.gov/sites/default/files/NICC/2-Predictive%20Services/Intelligence/Annual%20Reports/2025/annual_report_2025_4.pdf#page=28). 2,126 crew requests, of which 1,530 were filled, 264 were canceled and 332 were unable to fill. PDF SHA-256 `2bdf509ca59509daab004cdb710be4f79fbe7f5e19264d4d390c69bbd89de266`.
- **Status:** U.S. federal statistical publications. Only the four reconciled counts per year are stored in `web/nicc.json`, with the source URL and PDF hash. Counts are requests, not people or minutes.
- **Refresh:** `python3 scripts/fetch_data.py --only nicc` needs `curl` and `pdftotext`.

## Labelled test fixture

`data/fixtures.json` is an author-defined 96-hour schedule. Its 24-hour duty and 48-hour off-duty blocks follow the example periods in the [BLS Firefighters occupational outlook](https://www.bls.gov/ooh/protective-service/firefighters.htm). Those periods are examples for firefighters generally. They are not a measurement of the London appliances, and the fixture is not served on the page. The file is marked `"fixture": true`.

## Considered and not used

[ICS-209-PLUS](https://research.fs.usda.gov/firelab/products/dataandtools/ics-209-plus) incident summaries are not crew travel, duty or return diaries. They are not in the ledger. Named shift rosters of individual firefighters are personal data and are not in the London mobilisation file.
