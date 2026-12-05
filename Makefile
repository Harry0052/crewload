.PHONY: build test demo data
build:
	java src/CrewLoad.java --export data/fixtures.json
	java src/CrewLoad.java --observed data/lfb-slim.csv.gz data/lfb-source.properties web/ledger.json

test: build
	java src/CrewLoad.java --test
	python3 scripts/check_sql.py
	node --check web/app.mjs
	node --test tests/report.test.mjs

demo: build
	python3 -m http.server --bind 127.0.0.1 --directory web 8080

data:
	python3 scripts/fetch_data.py
