# Contributing

Run `make test` before opening a pull request. It rebuilds the fixture and the observed ledger, then checks Java, SQLite and the docs against those bytes.

`make data` refreshes the London mobilisation extract and the NICC counts. The mobilisation step needs `curl`. The NICC step needs `pdftotext`. Commit the new hash, row counts and any changed totals in `docs/data-sources.md` and `docs/validation.md` in the same change.

Keep these rules:

- Published mobilisation rows and public aggregates are the observed inputs. An author-defined schedule stays in `data/fixtures.json`, with `"fixture": true`, and stays off the page.
- A blank return, a missing clock, or a gap between mobilisations stays unknown. Do not store it as rest or off-duty.
- Duplicate mobilisation ids that disagree on anything other than borough or ward must fail the extract rather than be averaged.
- Do not add firefighter names, contact details, or records that are not already in a public file.
- The page uses relative URLs so it loads at `/crewload/` on GitHub Pages.

Open a scoped issue for changes to what the ledger counts.
