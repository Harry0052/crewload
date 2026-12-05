# Third-party notices

No third-party Java, Python, or browser packages are bundled.

- The runtime is the Java 21 standard library (OpenJDK), used to run `src/CrewLoad.java`.
- Python’s standard-library `sqlite3`, `gzip` and `csv` modules check the ledger. Refreshing sources uses `curl` and, for the NICC PDFs, Poppler `pdftotext`. Those tools are not vendored.
- London Fire Brigade Mobilisation Records are included as the derived extract `data/lfb-slim.csv.gz`. The source file is licensed under the [Open Government Licence v2.0](https://www.nationalarchives.gov.uk/doc/open-government-licence/version/2/). Contains public sector information licensed under the Open Government Licence v2.0. See `docs/data-sources.md` for the file hash and row count.
- NICC annual-report counts in `web/nicc.json` are four reconciled figures per year from U.S. federal statistical publications, stored with the source URL and PDF hash.

The project code is MIT. The data extract keeps the Open Government Licence.
