# CrewLoad maintainer notes

`make test` verifies the Java ledger, the SQL reconciliation and the published JSON invariants. `make demo` rebuilds the web payload and serves it on port 8080. `make data` refreshes the London Fire Brigade mobilisation extract and the NICC aggregates. Public mobilisation records, public aggregates, and clearly labelled test fixtures are the allowed inputs. Never treat an unrecorded interval as rest, and never present this tool as staffing guidance.
