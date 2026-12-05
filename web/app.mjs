const byId = (id) => document.getElementById(id);
const display = (number) => Intl.NumberFormat("en-US").format(number);
const MONTHS = ["January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December"];

const el = (tag, content = "") => Object.assign(document.createElement(tag), { textContent: content });

function prettyDay(iso) {
  const [year, month, day] = iso.slice(0, 10).split("-").map(Number);
  return `${day} ${MONTHS[month - 1]} ${year}`;
}

function duration(seconds) {
  const negative = seconds < 0;
  let rest = Math.abs(seconds);
  const hours = Math.floor(rest / 3600);
  rest -= hours * 3600;
  const minutes = Math.floor(rest / 60);
  const remain = rest - minutes * 60;
  const parts = [];
  if (hours) parts.push(`${display(hours)} h`);
  if (minutes) parts.push(`${minutes} min`);
  if (remain || !parts.length) parts.push(`${remain} s`);
  return (negative ? "−" : "") + parts.join(" ");
}

function shareText(travel, attendance) {
  if (!attendance) return "—";
  return `${(100 * travel / attendance).toFixed(1)}%`;
}

function csvCell(value) {
  const text = String(value ?? "");
  return /[",\n]/.test(text) ? `"${text.replaceAll("\"", "\"\"")}"` : text;
}

let ledger;
let observed;
let sortKey = "attendanceCompleteSeconds";
let sortDir = -1;

function renderFinding() {
  const counts = ledger.counts;
  const seconds = ledger.seconds;
  const source = ledger.source;
  const share = shareText(seconds.travel, seconds.attendanceComplete);
  const recorded = counts.returnedRecorded === 1
    ? "One mobilisation records a return time."
    : `${display(counts.returnedRecorded)} mobilisations record a return time.`;
  const reconcile = counts.secondMismatches === 0
    ? "those seconds reconcile exactly"
    : `those seconds contain ${display(counts.secondMismatches)} mismatches`;
  byId("finding-count").textContent = display(counts.returnedBlank);
  byId("finding-copy").textContent = `From ${prettyDay(source.mobilisedFirst)} through ${prettyDay(source.mobilisedLast)}, ${recorded.charAt(0).toLowerCase()}${recorded.slice(1)} On ${display(counts.completeSeconds)} rows with turnout, travel and attendance all published, ${reconcile}, and ${share} of that attendance is travel.`;
  byId("finding-dedupe").textContent = `The published file has ${display(source.rawRows)} rows. This count keeps ${display(counts.rows)} unique mobilisation ids and drops ${display(source.extraRowsRemoved)} extra copies.`;
  byId("finding-source").append(document.createTextNode(` Retrieved ${prettyDay(source.retrieved)}.`));

  const turnoutShare = shareText(seconds.turnout, seconds.attendanceComplete);
  const mix = byId("mix");
  byId("mix-turnout").style.flexGrow = String(seconds.turnout);
  byId("mix-travel").style.flexGrow = String(seconds.travel);
  mix.setAttribute("aria-label", `Turnout ${turnoutShare}, ${duration(seconds.turnout)}. Travel ${share}, ${duration(seconds.travel)}.`);
  const legend = byId("mix-legend");
  legend.replaceChildren();
  for (const [name, klass, value] of [
    ["Turnout", "turnout", seconds.turnout],
    ["Travel", "travel", seconds.travel],
  ]) {
    const line = el("span");
    const swatch = el("span");
    swatch.className = `swatch ${klass}`;
    swatch.setAttribute("aria-hidden", "true");
    line.append(swatch, document.createTextNode(`${name} ${shareText(value, seconds.attendanceComplete)} · ${duration(value)}`));
    legend.append(line);
  }

  const cards = [
    ["Unique mobilisations", display(counts.rows)],
    ["Travel share", share],
    ["Recorded travel", duration(seconds.travel)],
    ["From home station", display(counts.homeRows)],
  ];
  byId("metrics").replaceChildren(...cards.map(([name, value]) => {
    const item = el("div");
    item.append(el("dt", name), el("dd", value));
    return item;
  }));
}

function stationOptions() {
  const names = [...new Set(ledger.appliances.map((row) => row.homeStation).filter(Boolean))].sort((a, b) => a.localeCompare(b));
  const select = byId("station");
  for (const name of names) select.append(new Option(name, name));
}

function shareOf(row) {
  return row.attendanceCompleteSeconds ? row.travelSeconds / row.attendanceCompleteSeconds : -1;
}

function visibleAppliances() {
  const station = byId("station").value;
  const query = byId("appliance").value.trim().toLowerCase();
  const rows = ledger.appliances.filter((row) => {
    if (station && row.homeStation !== station) return false;
    if (query && !row.code.toLowerCase().includes(query)) return false;
    return true;
  });
  const direction = sortDir;
  rows.sort((a, b) => {
    const left = sortKey === "share" ? shareOf(a) : a[sortKey];
    const right = sortKey === "share" ? shareOf(b) : b[sortKey];
    if (typeof left === "string" || typeof right === "string") return String(left).localeCompare(String(right)) * direction;
    return (left - right) * direction;
  });
  return rows;
}

function renderSort() {
  for (const button of document.querySelectorAll("[data-sort]")) {
    const header = button.closest("th");
    const active = button.dataset.sort === sortKey;
    header.setAttribute("aria-sort", active ? (sortDir > 0 ? "ascending" : "descending") : "none");
    button.textContent = button.dataset.label;
  }
}

function renderTable() {
  const rows = visibleAppliances();
  const travel = rows.reduce((sum, row) => sum + row.travelSeconds, 0);
  const attendance = rows.reduce((sum, row) => sum + row.attendanceCompleteSeconds, 0);
  const noun = rows.length === 1 ? "appliance" : "appliances";
  byId("appliance-summary").textContent = rows.length
    ? `${display(rows.length)} ${noun} · complete attendance ${duration(attendance)} · travel ${duration(travel)} (${shareText(travel, attendance)})`
    : "No appliances match this filter.";
  renderSort();
  const body = byId("schedule");
  body.replaceChildren(...rows.map((row) => {
    const tr = el("tr");
    const head = el("th", row.code);
    head.scope = "row";
    tr.append(head);
    const cells = [
      row.homeStation || "Unrecorded",
      display(row.mobilisations),
      display(row.homeRows),
      display(row.attendanceCompleteSeconds),
      display(row.travelSeconds),
      display(row.turnoutSeconds),
    ];
    for (const value of cells) tr.append(el("td", value));
    const shareCell = el("td");
    shareCell.append(el("span", shareText(row.travelSeconds, row.attendanceCompleteSeconds)));
    const bar = el("span");
    bar.className = "sharebar";
    bar.style.setProperty("--share", row.attendanceCompleteSeconds ? String(row.travelSeconds / row.attendanceCompleteSeconds) : "0");
    bar.setAttribute("aria-hidden", "true");
    shareCell.append(bar);
    tr.append(shareCell);
    return tr;
  }));
  if (!rows.length) {
    const tr = el("tr");
    const cell = el("td", "No appliances match this filter.");
    cell.colSpan = 8;
    tr.append(cell);
    body.append(tr);
  }
}

function renderNotes() {
  const note = byId("disagreements");
  if (!ledger.homeStationDisagreements.length) {
    note.textContent = "";
    return;
  }
  const text = ledger.homeStationDisagreements.map((item) => {
    const stations = item.stations.map((station) => {
      const noun = station.rows === 1 ? "home-station row" : "home-station rows";
      return `${station.station} (${display(station.rows)} ${noun})`;
    }).join("; ");
    return `${item.appliance} has more than one home-station label: ${stations}. The table uses the modal label.`;
  }).join(" ");
  note.textContent = text;
}

function renderSources() {
  const source = ledger.source;
  const counts = ledger.counts;
  const seconds = ledger.seconds;
  const longest = ledger.longest;
  const root = byId("provenance");
  root.replaceChildren();
  const facts = [
    ["Publisher", source.publisher],
    ["Dataset", source.dataset],
    ["Retrieved", prettyDay(source.retrieved)],
    ["File SHA-256", source.sha256],
    ["Published rows", display(source.rawRows)],
    ["Unique mobilisations", display(counts.rows)],
    ["Window", `${source.mobilisedFirst.replace("T", " ")} through ${source.mobilisedLast.replace("T", " ")} (${display(source.distinctDays)} continuous days)`],
    ["Complete second rows", display(counts.completeSeconds)],
    ["Turnout + travel mismatches", display(counts.secondMismatches)],
    ["Turnout seconds", display(seconds.turnout)],
    ["Travel seconds", display(seconds.travel)],
    ["Attendance seconds, complete rows", display(seconds.attendanceComplete)],
    ["Return time recorded", display(counts.returnedRecorded)],
    ["Maximum |clock − attendance|", `${counts.maxAbsClockDeltaSeconds} seconds`],
  ];
  const list = document.createElement("dl");
  list.className = "facts";
  for (const [name, value] of facts) {
    const term = el("dt", name);
    const detail = el("dd");
    if (name === "File SHA-256") detail.append(el("code", value));
    else detail.textContent = value;
    list.append(term, detail);
  }
  root.append(list);

  const paragraphs = [
    source.attribution,
    `Duplicate mobilisation ids: ${display(source.duplicateIdGroups)} groups (${display(source.exactCopyGroups)} exact copies, ${display(source.boroughOrWardConflictGroups)} groups whose copies differ only in borough or ward). ${display(source.extraRowsRemoved)} extra rows were removed before the totals. The extract keeps the first copy. Rows that disagree on any other field stop the build.`,
    `${display(counts.incompleteSeconds)} rows omit turnout or travel seconds. Their attendance is excluded from the travel share. Attendance on every kept row sums to ${display(seconds.attendanceAll)} seconds.`,
    `Minute clocks and the published attendance seconds differ by at most ${counts.maxAbsClockDeltaSeconds} seconds on every kept row (${display(counts.clockViolations)} rows differ by 60 seconds or more). Performance flag 1 matches pump order 1, flag 2 matches pump order 2, and “Not Used” matches pump order 3 or higher (${display(counts.perfViolations)} exceptions).`,
    `Scene time is a difference of minute clocks on ${display(counts.sceneRows)} rows (${display(seconds.sceneClock)} seconds). Each of those rows can be wrong by up to 59 seconds, so the sum’s bound is ${display(counts.sceneErrorBoundSeconds)} seconds. ${display(counts.sceneUnrecorded)} rows have no leave-scene time. Scene time is not part of the headline.`,
    `The highest published attendance is ${display(longest.attendanceSeconds)} seconds. ${display(longest.rowsAtMaximum)} rows sit on that value and none are higher. A pile-up on a round number can be a ceiling in the published field, so it is not treated as a proven operational maximum. The earliest of those rows is mobilisation ${longest.id}, incident ${longest.incident}, appliance ${longest.appliance}, ${longest.mobilised.replace("T", " ")}.`,
  ];
  if (ledger.returns.length) {
    paragraphs.push(ledger.returns.map((row) => {
      const secondsNote = row.turnoutSeconds == null || row.travelSeconds == null
        ? "Turnout and travel seconds are blank on that row."
        : `Turnout ${display(row.turnoutSeconds)} seconds, travel ${display(row.travelSeconds)} seconds.`;
      const station = row.station ? `deployed from ${row.station}` : "deployed-from station unrecorded";
      return `The recorded return is mobilisation ${row.id}, incident ${row.incident}, appliance ${row.appliance} (home station ${row.homeStation || "unrecorded"}; ${station}), mobilised ${row.mobilised.replace("T", " ")}, attendance ${display(row.attendanceSeconds)} seconds. ${secondsNote}`;
    }).join(" "));
  }
  paragraphs.push(
    `Home station rows: ${display(counts.homeRows)}. Other station rows: ${display(counts.otherRows)}. Location unrecorded: ${display(counts.unknownLocationRows)}. The extract omits borough, ward and delay codes. It has appliance codes and station names from the public file, not firefighter names.`,
    "The author-defined 96-hour schedules remain in the test suite as a labelled fixture. They are not part of this page.",
  );
  for (const text of paragraphs) root.append(el("p", text));

  const links = el("p");
  const dataset = el("a", "Dataset page");
  dataset.href = source.datasetUrl;
  const download = el("a", "Source CSV");
  download.href = source.downloadUrl;
  const licence = el("a", source.licence);
  licence.href = source.licenceUrl;
  links.append(dataset, document.createTextNode(" · "), download, document.createTextNode(" · "), licence);
  root.append(links);
}

function showObserved() {
  const row = observed.find((item) => String(item.year) === byId("year").value);
  if (!row) return;
  byId("report-link").href = row.source;
  byId("counts").replaceChildren(...[
    ["Requests", row.requests],
    ["Filled", row.filled],
    ["Canceled", row.canceled],
    ["Unable to fill", row.unavailable],
  ].map(([name, value]) => {
    const item = el("div");
    item.append(el("dt", name), el("dd", display(value)));
    return item;
  }));
}

function fillYears() {
  const select = byId("year");
  const years = [...observed].sort((a, b) => b.year - a.year);
  select.replaceChildren(...years.map((row) => new Option(String(row.year), String(row.year))));
  showObserved();
}

byId("export").addEventListener("click", () => {
  if (!ledger) return;
  const rows = visibleAppliances();
  const header = "appliance,home_station,mobilisations,home_rows,other_rows,unknown_location_rows,complete_rows,attendance_complete_seconds,travel_seconds,turnout_seconds";
  const lines = rows.map((row) => [
    row.code, row.homeStation, row.mobilisations, row.homeRows, row.otherRows, row.unknownLocationRows,
    row.completeRows, row.attendanceCompleteSeconds, row.travelSeconds, row.turnoutSeconds,
  ].map(csvCell).join(","));
  const blob = new Blob([[header, ...lines].join("\n") + "\n"], { type: "text/csv;charset=utf-8" });
  const url = URL.createObjectURL(blob);
  const link = el("a");
  link.href = url;
  link.download = "crewload-appliances.csv";
  link.click();
  setTimeout(() => URL.revokeObjectURL(url), 1000);
});

for (const button of document.querySelectorAll("[data-sort]")) {
  button.dataset.label = button.textContent;
  button.addEventListener("click", () => {
    const key = button.dataset.sort;
    if (sortKey === key) sortDir = -sortDir;
    else {
      sortKey = key;
      sortDir = key === "code" || key === "homeStation" ? 1 : -1;
    }
    renderTable();
  });
}

async function get(path) {
  const response = await fetch(path);
  if (!response.ok) throw new Error("Dataset unavailable");
  return response.json();
}

const values = await Promise.allSettled([get("./ledger.json"), get("./nicc.json")]);
if (values[0].status === "fulfilled") {
  ledger = values[0].value;
  renderFinding();
  stationOptions();
  renderNotes();
  renderSources();
  renderTable();
  byId("station").addEventListener("change", renderTable);
  byId("appliance").addEventListener("input", renderTable);
  document.body.dataset.ready = "ledger";
} else {
  byId("finding-copy").textContent = "The ledger file did not load. Serve this folder over HTTP so ledger.json can be read.";
  byId("export").disabled = true;
  byId("appliance-summary").textContent = "Ledger unavailable.";
}
if (values[1].status === "fulfilled") {
  observed = values[1].value;
  byId("year").addEventListener("change", showObserved);
  fillYears();
} else {
  byId("counts").append(el("div", "Historical request counts could not be loaded."));
}
