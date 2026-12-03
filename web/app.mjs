const byId = (id) => document.getElementById(id);
const display = (number) => Intl.NumberFormat('en-US').format(number);
const hours = (number) => display(number / 60);
const year = byId('year');
const assignee = byId('assignee');
const filter = byId('filter');
let data, observed;

const el = (tag, content = '') => Object.assign(document.createElement(tag), { textContent: content });

function showObserved() {
  const row = observed.find((r) => String(r.year) === year.value);
  if (!row) return;
  byId('report-link').href = row.source;
  byId('counts').replaceChildren(...[
    ['Requests', row.requests], ['Filled', row.filled], ['Canceled', row.canceled],
    ['Unable to fill', row.unavailable],
  ].map(([name, value]) => {
    const item = el('div');
    item.append(el('dt', name), el('dd', display(value)));
    return item;
  }));
}

function compare() {
  const baseline = data.plans['Crew A'];
  const alternative = data.plans[assignee.value];
  return { baseline, alternative, rows: baseline.crews.map((before, i) => ({ before, after: alternative.crews[i] })) };
}

function render() {
  const { baseline, alternative, rows } = compare();
  const peakBefore = Math.max(...baseline.crews.map((r) => r.duty));
  const peakAfter = Math.max(...alternative.crews.map((r) => r.duty));
  const missing = Object.entries(alternative.missingMinutes).filter(([, minutes]) => minutes);
  const coverage = missing.length ? missing.map(([name, minutes]) => `${name}: ${hours(minutes)}h unassigned`).join('; ') : 'All shifts covered';
  byId('headline').textContent = `Peak known duty: ${hours(peakBefore)}h → ${hours(peakAfter)}h. ${coverage}.`;
  const selected = filter.value === '' ? rows : rows.filter(({ before, after }) => Math.max(before.duty, after.duty) >= filter.valueAsNumber * 60);
  byId('schedule').replaceChildren(...selected.map(({ before, after }) => {
    const row = el('tr');
    const head = el('th', before.name);
    head.scope = 'row';
    row.append(head);
    for (const [key, value] of [before.duty, after.duty, after.travel, after.offDuty, after.unknown, after.longest].entries()) {
      const cell = el('td', hours(value));
      if (key < 2) {
        const meter = el('meter');
        meter.className = 'meter';
        meter.max = data.reviewMinutes;
        meter.value = value;
        meter.setAttribute('aria-hidden', 'true');
        cell.append(meter);
      }
      row.append(cell);
    }
    return row;
  }));
  if (!selected.length) {
    const row = el('tr');
    const cell = el('td', 'No crews match this display filter.');
    cell.colSpan = 7;
    row.append(cell);
    byId('schedule').append(row);
  }
}

byId('export').addEventListener('click', () => {
  if (!data) return;
  const { rows } = compare();
  const columns = 'crew,plan_a_duty_minutes,plan_b_duty_minutes,plan_b_travel_minutes,plan_b_off_duty_minutes,plan_b_unknown_minutes,plan_b_longest_duty_minutes';
  const csv = [columns, ...rows.map(({before, after}) => [before.name, before.duty, after.duty, after.travel, after.offDuty, after.unknown, after.longest].join(','))].join('\n') + '\n';
  const url = URL.createObjectURL(new Blob([csv], {type: 'text/csv;charset=utf-8'}));
  const link = el('a');
  link.href = url;
  link.download = 'crewload-comparison.csv';
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
});

async function get(path) {
  const response = await fetch(path);
  if (!response.ok) throw new Error('Dataset unavailable');
  return response.json();
}

const values = await Promise.allSettled([get('./plans.json'), get('./nicc.json')]);
if (values[0].status === 'fulfilled') {
  data = values[0].value;
  assignee.addEventListener('change', render);
  filter.addEventListener('input', render);
  render();
} else {
  byId('headline').textContent = 'Schedule data could not be loaded.';
  byId('export').disabled = true;
}
if (values[1].status === 'fulfilled') {
  observed = values[1].value;
  year.addEventListener('change', showObserved);
  showObserved();
} else {
  byId('counts').append(el('div', 'Historical data could not be loaded.'));
}
