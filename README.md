# CrewLoad

**Public demo:** [CrewLoad Workload Ledger](https://crewload-research.harrymalhi.chatgpt.site/)

CrewLoad compares precise anonymous duty ledgers across tabletop scenarios and separately shows observed national historical firefighter crew request figures. Missing time stays unknown, even if a proposed reassignment has the same scheduled coverage.

## Start

`make demo` builds and serves the app on [localhost:8080](http://localhost:8080). Use Java 21 or newer, Python 3 and Make. For test-only commands add Node 22 or newer; no third-party runtime installs are required.

- Change the report year to compare official NICC aggregate orders.
- Choose the final shift's assignee in Plan B to see duty, travel, off-duty, unknown time, and longest recorded duty.
- Choose **Unassigned** to see the uncovered shift, or download the comparison as CSV.

This is a planning research exhibit, not a staffing, medical, deployment, or compliance decision tool. Off-duty is not measured sleep. National orders are not duty minutes, and no individual records or live staffing data are used.

## Verify

`make test` runs the Java ledger assertions, SQL reconciliation, browser script syntax check, and data integrity tests. `make data` regenerates the federal aggregate data snapshot using curl and pdftotext. The Java engine is portable; Python SQLite is an independent analytical check only. The browser code only reads precomputed results.

See [architecture](docs/ARCHITECTURE.md), [data sources](docs/data-sources.md), [validation](docs/validation.md) and [foundation decisions](docs/foundation.md). A Pages workflow is included; enable GitHub Actions under Pages when the authorized repository is available. Next step: add additional independently documented tabletop cases without adding employee data.

## License

[MIT](LICENSE) for original code, and [contribution guide](CONTRIBUTING.md) for changes.
