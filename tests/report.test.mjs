import { test } from 'node:test';
import assert from 'node:assert/strict';
import { existsSync, readFileSync, statSync } from 'node:fs';

const read = (path) => readFileSync(new URL('../' + path, import.meta.url), 'utf8');
const json = (path) => JSON.parse(read(path));
const quotes = (text, value) => {
  const digits = String(value);
  const grouped = digits.replace(/\B(?=(\d{3})+(?!\d))/g, ',');
  return text.includes(digits) || text.includes(grouped);
};

function manifest(path) {
  return Object.fromEntries(read(path).split('\n').filter((line) => line && !line.startsWith('#')).map((line) => {
    const split = line.indexOf('=');
    return [line.slice(0, split), line.slice(split + 1)];
  }));
}

test('NICC reports reconcile crew request totals and record PDF hashes', () => {
  for (const row of json('web/nicc.json')) {
    assert.equal(row.requests, row.filled + row.canceled + row.unavailable);
    assert.match(row.sha256, /^[a-f0-9]{64}$/);
    assert.match(row.source, /^https:\/\/www\.nifc\.gov\//);
  }
});

test('author-defined schedules stay a labelled fixture outside the site', () => {
  const fixture = json('data/fixtures.json');
  assert.equal(fixture.fixture, true);
  assert.match(fixture.label, /test fixture/i);
  for (const plan of Object.values(fixture.plans)) for (const row of plan.crews) {
    assert.equal(row.duty + row.offDuty + row.unknown, fixture.reviewMinutes);
    assert.ok(row.travel <= row.duty && row.longest <= row.duty);
  }
  assert.ok(fixture.plans.Unassigned.missingMinutes['Day 4'] > 0);
  assert.equal(existsSync(new URL('../web/plans.json', import.meta.url)), false);
});

test('observed ledger reconciles with the extract manifest', () => {
  const ledger = json('web/ledger.json');
  const meta = manifest('data/lfb-source.properties');
  assert.equal(ledger.fixture, false);
  assert.equal(ledger.counts.rows, Number(meta.deduped_rows));
  assert.equal(ledger.counts.returnedRecorded, Number(meta.returned_rows));
  assert.equal(ledger.counts.secondMismatches, 0);
  assert.equal(ledger.counts.clockViolations, 0);
  assert.equal(ledger.counts.perfViolations, 0);
  assert.ok(ledger.counts.maxAbsClockDeltaSeconds < 60);
  assert.equal(ledger.seconds.turnout + ledger.seconds.travel, ledger.seconds.attendanceComplete);
  assert.equal(ledger.counts.returnedBlank + ledger.counts.returnedRecorded, ledger.counts.rows);
  assert.equal(ledger.counts.completeSeconds + ledger.counts.incompleteSeconds, ledger.counts.rows);
  assert.equal(ledger.counts.homeRows + ledger.counts.otherRows + ledger.counts.unknownLocationRows, ledger.counts.rows);
  assert.equal(ledger.counts.sceneRows + ledger.counts.sceneUnrecorded, ledger.counts.rows);
  assert.equal(ledger.counts.sceneErrorBoundSeconds, 59 * ledger.counts.sceneRows);
  assert.equal(ledger.source.sha256, meta.sha256);
  assert.match(ledger.source.sha256, /^[a-f0-9]{64}$/);
  assert.equal(ledger.source.licence, 'Open Government Licence v2.0');
  assert.equal(Number(meta.raw_rows) - Number(meta.extra_rows_removed), ledger.counts.rows);
  assert.equal(ledger.returns.length, ledger.counts.returnedRecorded);
  assert.equal(ledger.longest.rowsAtMaximum >= 1, true);

  let mobilisations = 0;
  let turnout = 0;
  let travel = 0;
  let attendance = 0;
  let complete = 0;
  let home = 0;
  for (const row of ledger.appliances) {
    mobilisations += row.mobilisations;
    turnout += row.turnoutSeconds;
    travel += row.travelSeconds;
    attendance += row.attendanceCompleteSeconds;
    complete += row.completeRows;
    home += row.homeRows;
    assert.equal(row.turnoutSeconds + row.travelSeconds, row.attendanceCompleteSeconds);
    assert.equal(row.homeRows + row.otherRows + row.unknownLocationRows, row.mobilisations);
  }
  assert.equal(mobilisations, ledger.counts.rows);
  assert.equal(turnout, ledger.seconds.turnout);
  assert.equal(travel, ledger.seconds.travel);
  assert.equal(attendance, ledger.seconds.attendanceComplete);
  assert.equal(complete, ledger.counts.completeSeconds);
  assert.equal(home, ledger.counts.homeRows);
  assert.ok(ledger.appliances.some((row) => row.code === ledger.longest.appliance));
  for (const item of ledger.homeStationDisagreements) {
    const appliance = ledger.appliances.find((row) => row.code === item.appliance);
    assert.equal(appliance.homeStation, item.stations[0].station);
  }
});

test('the page uses relative links so it loads under /crewload/', () => {
  const html = read('web/index.html');
  const app = read('web/app.mjs');
  assert.equal(/\s(?:src|href)="\//.test(html), false);
  assert.match(html, /href="\.\/style\.css"/);
  assert.match(html, /src="\.\/app\.mjs"/);
  assert.match(app, /get\("\.\/ledger\.json"\)/);
  assert.match(app, /get\("\.\/nicc\.json"\)/);
  assert.match(app, /await fetch\(path\)/);
  assert.equal(app.includes('plans.json'), false);
});

test('docs quote the ledger, the source hash, and the NICC totals', () => {
  const ledger = json('web/ledger.json');
  const nicc = json('web/nicc.json');
  const readme = read('README.md');
  const validation = read('docs/validation.md');
  const sources = read('docs/data-sources.md');
  for (const needle of [
    ledger.counts.returnedBlank,
    ledger.counts.rows,
    ledger.source.rawRows,
    ledger.seconds.travel,
    ledger.seconds.attendanceComplete,
  ]) {
    assert.ok(quotes(readme, needle), `README missing ${needle}`);
    assert.ok(quotes(validation, needle), `validation missing ${needle}`);
  }
  assert.ok(readme.includes(ledger.source.sha256));
  assert.ok(validation.includes(ledger.source.sha256));
  for (const needle of [
    ledger.seconds.turnout,
    ledger.counts.completeSeconds,
    ledger.counts.maxAbsClockDeltaSeconds,
    ledger.counts.sceneErrorBoundSeconds,
    ledger.counts.homeRows,
    ledger.source.extraRowsRemoved,
    ledger.longest.attendanceSeconds,
    ledger.returns[0].id,
  ]) assert.ok(quotes(validation, needle), `validation missing ${needle}`);
  for (const item of ledger.homeStationDisagreements) {
    assert.ok(validation.includes(item.appliance));
    for (const station of item.stations) {
      assert.ok(validation.includes(station.station));
      assert.ok(quotes(validation, station.rows));
    }
  }
  assert.ok(validation.includes(`${ledger.longest.rowsAtMaximum} rows`));
  for (const needle of [ledger.source.sha256, ledger.source.rawRows, ledger.counts.rows, 'Open Government Licence v2.0']) {
    assert.ok(quotes(sources, needle), `data-sources missing ${needle}`);
  }
  for (const row of nicc) {
    assert.ok(quotes(sources, row.requests), `data-sources missing ${row.requests}`);
    assert.ok(quotes(readme, row.requests), `README missing ${row.requests}`);
  }
  const shot = new URL('../docs/screenshot.png', import.meta.url);
  assert.equal(existsSync(shot), true);
  assert.ok(statSync(shot).size > 10000);
});
