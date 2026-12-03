import { test } from 'node:test';
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
const data = (file) => JSON.parse(readFileSync(new URL('../web/' + file, import.meta.url)));

test('real reports reconcile crew request totals and record PDF hashes', () => {
  for (const r of data('nicc.json')) {
    assert.equal(r.requests, r.filled + r.canceled + r.unavailable);
    assert.match(r.sha256, /^[a-f0-9]{64}$/);
    assert.match(r.source, /^https:\/\/www\.nifc\.gov\//);
  }
});

test('fixed schedule partitions and unassigned alternative are consistent', () => {
  const r = data('plans.json');
  for (const plan of Object.values(r.plans)) for (const row of plan.crews) {
    assert.equal(row.duty + row.offDuty + row.unknown, r.reviewMinutes);
    assert.ok(row.travel <= row.duty && row.longest <= row.duty);
  }
  assert.ok(r.plans.Unassigned.missingMinutes['Day 4'] > 0);
});
