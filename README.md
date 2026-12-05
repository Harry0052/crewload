# CrewLoad

[![Verify CrewLoad](https://github.com/Harry0052/crewload/actions/workflows/ci.yml/badge.svg)](https://github.com/Harry0052/crewload/actions/workflows/ci.yml)
[![MIT licence](https://img.shields.io/badge/licence-MIT-1e2e27)](LICENSE)
[![Java 21](https://img.shields.io/badge/Java-21-6f2f16)](src/CrewLoad.java)

**Live demo:** [CrewLoad on GitHub Pages](https://harry0052.github.io/crewload/)

The Pages site is this repository’s static `web/` directory, served at `/crewload/`. The same exhibit is also at [crewload-research.harrymalhi.chatgpt.site](https://crewload-research.harrymalhi.chatgpt.site/). Pages deploys from [`.github/workflows/pages.yml`](.github/workflows/pages.yml) on every push to `main`, after the repository setting **Settings → Pages → Build and deployment → Source: GitHub Actions** is on.

CrewLoad is a Java 21 ledger of published London Fire Brigade pumping-appliance mobilisations. From 1 January 2025 through 30 October 2026, **393,580** of **393,581** unique mobilisations leave the available-again time blank. On the 391,769 rows where turnout, travel and attendance seconds are all present, turnout plus travel equals attendance with zero mismatches, and **117,440,213** of **147,484,699** attendance seconds (79.6%) are travel.

![CrewLoad ledger: 393,580 mobilisations with no return time](docs/screenshot.png)

The published file has 395,972 rows. The ledger drops 2,391 extra copies of the same mobilisation id before it counts. NICC’s separate U.S. crew-request totals are 3,350 in 2024 and 2,126 in 2025. This is a research exhibit. Unrecorded time stays unknown, and the page is not dispatch, welfare, or compliance guidance.

## Run

`make demo` rebuilds the JSON and serves the page on [localhost:8080](http://localhost:8080). Java 21 or newer, Python 3 and Make are enough. `make test` also uses Node 22 to check the page script. No third-party packages are installed.

`make data` re-downloads the official mobilisation CSV and the NICC annual-report pages. The NICC step needs `pdftotext` (Poppler). The committed extract is what the tests and the page use when the network is off.

## Architecture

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

Java reads `data/lfb-slim.csv.gz`, checks it against `data/lfb-source.properties`, and writes `web/ledger.json`. Python’s SQLite sums are a second implementation of the same totals. The browser only reads the JSON. Author-defined 96-hour schedules live in `data/fixtures.json` and are exercised by the tests. They are not on the page.

## Data

The mobilisation extract is London Fire Brigade’s “2025 onwards” CSV, retrieved 4 December 2026, SHA-256 `d4358ab8722a993ba5d2a3d343d16093d4a2e11b281820da49c4b4f0580047c5`, under the [Open Government Licence v2.0](https://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/). Contains public sector information licensed under the Open Government Licence v2.0. Row counts, the dedupe rule, and the NICC series are in [docs/data-sources.md](docs/data-sources.md). Reconciliation is in [docs/validation.md](docs/validation.md).

## Publish

With a token that can administer the repository:

```bash
gh api -X POST repos/Harry0052/crewload/pages -f build_type=workflow
gh api -X PATCH repos/Harry0052/crewload -f homepage=https://harry0052.github.io/crewload/
```

Both calls returned HTTP 403 (`Resource not accessible by integration`) from the token available in this environment. The workflow itself does not try to create the Pages site.

## Licence

[MIT](LICENSE) for the code. The mobilisation extract keeps its Open Government Licence. See [CONTRIBUTING](CONTRIBUTING.md), [SECURITY](SECURITY.md) and [THIRD_PARTY_NOTICES](THIRD_PARTY_NOTICES.md).
